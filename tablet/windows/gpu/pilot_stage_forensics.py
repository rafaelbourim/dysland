"""Number-only synthetic post-AUTH forensics; never opens a network or captures."""
from collections import defaultdict
from contextlib import contextmanager
from statistics import median
from time import perf_counter,monotonic_ns,sleep
import io,struct,unittest
from private_avc_pipe import Unit,encode_packet,ParentPipe
from authenticated_canary_commit_fixture import Accepted

class Samples:
    def __init__(self):self.data=defaultdict(list)
    @contextmanager
    def time(self,label):
        start=perf_counter()
        try:yield
        finally:self.add(label,1000*(perf_counter()-start))
    def add(self,label,value):
        if not 0<=value<600_000:raise ValueError('out-of-range metric')
        if len(self.data[label])<4096:self.data[label].append(value)
    def result(self):
        return {k:(len(v),round(median(v),3),round(sorted(v)[int(.95*(len(v)-1))],3))
                for k,v in self.data.items() if v}

REASONS={
 'Private child stalled':'child_no_packet_watchdog',
 'Private child pipe ended mid-unit':'child_pipe_eof',
 'Invalid private pipe header':'bad_packet_header',
 'Private packet is stale or untrusted':'packet_expired',
 'stale or revoked canary':'target_or_epoch_revoked',
 'canary changed before send':'target_revoked_before_tls',
 'canary has no dependency-safe AVC unit':'key_or_avc_dependency',
 'canary missing fresh SPS/PPS':'missing_decoder_config',
 'Authenticated exact target revoked':'target_or_epoch_revoked',
 'Canary startup timed out':'startup_watchdog',
}
def classify(exc):
    if str(exc) in REASONS:return REASONS[str(exc)]
    if isinstance(exc,(BrokenPipeError,ConnectionResetError)):return 'tls_closed'
    if isinstance(exc,TimeoutError):return 'timeout_unspecified'
    return 'other_closed'

class MeasuredParentPipe(ParentPipe):
    def __init__(self,*a,prove,emit,metrics,**kw):
        self.metrics=metrics
        self.reason=None
        def measured_proof(epoch):
            with metrics.time('parent_fresh_binding'):return prove(epoch)
        def measured_tls(key,frame):
            with metrics.time('tls_send'):emit(key,frame)
        super().__init__(*a,prove=measured_proof,emit=measured_tls,**kw)
        # Own queue instance only: no global hooks, unchanged blocking policy.
        get=self.q.get
        def measured_get(*args,**kwargs):
            with metrics.time('queue_wait'):
                unit=get(*args,**kwargs)
            if type(unit) is Unit:
                age=(self.now_ns()-unit.ready_ns)/1e6
                if age>=0:metrics.add('producer_to_parent_packet_age',age)
            return unit
        self.q.get=measured_get
    def deliver(self,*a,**kw):
        try:
            with self.metrics.time('parent_total'):return super().deliver(*a,**kw)
        except Exception as exc:
            self.reason=classify(exc)
            raise

class Test(unittest.TestCase):
    def fixture(self,frame,delay=0,clock_ns=None):
        t=monotonic_ns()
        wire=encode_packet(Unit(0,100,t,bytes.fromhex('000001671100000168220000016533')))+encode_packet(Unit(1,200,t,frame))
        def allowing(_):sleep(delay);return True
        self.closed=0
        def end():self.closed+=1
        self.metrics=Samples()
        return MeasuredParentPipe(Accepted(object(),object(),(1,2,3),(1920,1200)),
            read_stream=io.BytesIO(wire),prove=allowing,end_child=end,emit=lambda *_:None,
            metrics=self.metrics,now_ns=clock_ns)
    def test_cause_not_collapsed_into_peer_closed_key_request(self):
        pipe=self.fixture(bytes.fromhex('0000016101'))
        pipe.deliver()
        with self.assertRaises(PermissionError):pipe.deliver(force_key=True)
        self.assertEqual(pipe.reason,'key_or_avc_dependency')
        self.assertEqual(self.closed,1)
    def test_two_proofs_and_tls_independently_timed(self):
        pipe=self.fixture(bytes.fromhex('0000016101'),.005)
        try:pipe.deliver()
        finally:pipe.close()
        m=self.metrics.result()
        self.assertEqual(m['parent_fresh_binding'][0],2)
        self.assertEqual(m['tls_send'][0],1)
        self.assertGreaterEqual(m['parent_total'][1],10.)
        self.assertEqual(m['producer_to_parent_packet_age'][0],1)
    def test_freshness_refusal_gets_own_reason(self):
        pipe=self.fixture(bytes.fromhex('0000016101'),clock_ns=lambda:monotonic_ns()+160_000_000)
        with self.assertRaises(PermissionError):pipe.deliver()
        self.assertEqual(pipe.reason,'packet_expired')
        self.assertEqual(self.closed,1)
if __name__=='__main__':unittest.main()
