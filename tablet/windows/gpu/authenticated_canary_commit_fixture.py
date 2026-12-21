"""Parent-side one-shot authenticated canary SPEC/probe. Never imported by production."""
from dataclasses import dataclass
from time import monotonic
import re, threading

@dataclass(frozen=True)
class Accepted:
    attempt: object
    tls: object
    target: tuple
    geometry: tuple

class OneShot:
    def __init__(self, accepted_type, *, clock=monotonic):
        self.accepted_type=accepted_type
        self.clock=clock
        self.arm_until=0
        self.lock=threading.Lock()
    def arm_for(self, seconds):
        if type(seconds) is not int or not 1<=seconds<=120:raise ValueError("bounded opt-in only")
        with self.lock:self.arm_until=self.clock()+seconds
    def armed(self):
        with self.lock:return self.clock()<self.arm_until
    def claim(self, accepted, live):
        if type(accepted) is not self.accepted_type or not live():return False
        with self.lock:
            if self.clock()>=self.arm_until:return False
            self.arm_until=0
            return True

class CanaryCommit:
    """No transport except the verified parent's injected VIDEO callback."""
    def __init__(self, accepted, prove, end_child, emit, *, packet_limit, clock=monotonic):
        self.accepted,self.prove,self.end_child,self.emit=accepted,prove,end_child,emit
        self.limit=packet_limit
        self.clock=clock
        self.deadline=clock()+75
        self.dead=False
        self.pts=-1
        self.sps=self.pps=False
    def close(self):
        if not self.dead:
            self.dead=True
            self.end_child()
    def commit(self, epoch, seq, pts, packet, *, key_requested=False):
        try:
            if (self.dead or self.clock()>=self.deadline or epoch is not self.accepted
                or type(seq) is not int or seq != getattr(self,'seq',0)
                or type(pts) is not int or pts<=self.pts or not self.prove(self.accepted)):
                raise PermissionError("stale or revoked canary")
            if type(packet) is not bytes or not 0<len(packet)<self.limit:
                raise PermissionError("invalid canary payload size")
            kinds={n[0]&31 for n in re.split(rb"\x00\x00(?:\x00)?\x01",packet)[1:] if n}
            key=5 in kinds
            if not {1,5}&kinds or ((seq==0 or key_requested) and not key):
                raise PermissionError("canary has no dependency-safe AVC unit")
            if seq==0 and not {7,8}<=kinds:
                raise PermissionError("canary missing fresh SPS/PPS")
            if self.clock()>=self.deadline or not self.prove(self.accepted):
                raise PermissionError("canary changed before send")
            self.emit(key,packet)
            self.pts,self.seq=pts,seq+1
        except BaseException:
            self.close()
            raise

if __name__=='__main__':
    import unittest
    IDR=b'\x00\x00\x01\x67\x11\x00\x00\x01\x68\x22\x00\x00\x01\x65\x33'
    P=b'\x00\x00\x01\x61\x01'
    class Unit(unittest.TestCase):
        def setUp(self):
            self.now=1
            self.clock=lambda:self.now
            self.peer=Accepted(object(),object(),(1,2,3),(1920,1200))
            self.out=[];self.stops=[];self.valid=True
            self.c=CanaryCommit(self.peer,lambda p:self.valid,lambda:self.stops.append(1),
                                lambda *k:self.out.append(k),packet_limit=1024,clock=self.clock)
        def test_limited_one_shot(self):
            s=OneShot(Accepted,clock=self.clock)
            s.arm_for(7)
            self.assertFalse(s.claim(object(),lambda:True))
            self.assertFalse(s.claim(self.peer,lambda:False))
            self.assertTrue(s.claim(self.peer,lambda:True))
            self.assertFalse(s.claim(self.peer,lambda:True))
        def test_target_lost_during_checks_and_job_closed(self):
            proofs=iter((True,False))
            self.c.prove=lambda p:next(proofs)
            with self.assertRaises(PermissionError):self.c.commit(self.peer,0,1,IDR)
            self.assertEqual(self.out,[])
            self.assertEqual(self.stops,[1])
        def test_initial_idr_sps_pps_and_contiguous_order(self):
            self.c.commit(self.peer,0,1,IDR)
            self.c.commit(self.peer,1,2,P)
            with self.assertRaises(PermissionError):self.c.commit(self.peer,3,4,P)
            self.assertEqual(self.out,[(True,IDR),(False,P)])
            self.assertEqual(self.stops,[1])
        def test_wrong_peer_and_initial_non_idr(self):
            with self.assertRaises(PermissionError):self.c.commit(self.peer,0,1,P)
            self.assertEqual(self.out,[])
        def test_injected_transport_failure_never_retries(self):
            def fail(*_):raise IOError('partial video write')
            self.c.emit=fail
            with self.assertRaises(IOError):self.c.commit(self.peer,0,1,IDR)
            with self.assertRaises(PermissionError):self.c.commit(self.peer,0,1,IDR)
            self.assertEqual(self.stops,[1])
    unittest.main()
