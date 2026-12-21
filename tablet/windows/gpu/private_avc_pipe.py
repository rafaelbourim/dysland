"""Private Job pipe protocol for an explicitly authenticated monitor pilot.
No socket/listener, auth handshake, installed imports, or automatic activation.
"""
import queue, struct, threading
from dataclasses import dataclass
from time import monotonic
from authenticated_canary_commit_fixture import CanaryCommit

MAGIC=b'DSW1'
HEADER=struct.Struct('!4sIQQI') # magic, sequence, source PTS, local QPC ns, payload size
MAX_PAYLOAD=2*1024*1024
MAX_PACKETS=2**32
MAX_AGE_NS=150_000_000

@dataclass(frozen=True)
class Unit:
    seq:int
    pts:int
    ready_ns:int
    body:bytes

def encode_packet(unit, limit=MAX_PAYLOAD):
    if (type(unit) is not Unit or type(unit.seq) is not int or not 0<=unit.seq<MAX_PACKETS
        or type(unit.pts) is not int or not 0<=unit.pts<2**63
        or type(unit.ready_ns) is not int or not 0<unit.ready_ns<2**63
        or type(unit.body) is not bytes or not 1<=len(unit.body)<=limit):
        raise ValueError("Invalid private AVC frame")
    return HEADER.pack(MAGIC,unit.seq,unit.pts,unit.ready_ns,len(unit.body))+unit.body

def read_exact(pipe,n):
    chunks=bytearray()
    while len(chunks)<n:
        block=pipe.read(n-len(chunks))
        if not block:raise EOFError("Private child pipe ended mid-unit")
        if not isinstance(block,bytes) or len(block)>n-len(chunks):
            raise ValueError("Invalid private pipe read")
        chunks.extend(block)
    return bytes(chunks)

def read_packet(pipe, limit=MAX_PAYLOAD):
    magic,seq,pts,tick,size=HEADER.unpack(read_exact(pipe,HEADER.size))
    if (magic!=MAGIC or seq>=MAX_PACKETS or pts>=2**63 or not 0<tick<2**63 or not 1<=size<=limit):
        raise ValueError("Invalid private pipe header")
    return Unit(seq,pts,tick,read_exact(pipe,size))

class ParentPipe:
    def __init__(self, accepted, *, read_stream, prove, end_child, emit, clock=monotonic, now_ns=None,
                 limit=MAX_PAYLOAD, max_age_ns=MAX_AGE_NS):
        from time import monotonic_ns
        self.clock=clock
        self.now_ns=now_ns or monotonic_ns
        self.max_age_ns=max_age_ns
        self.q=queue.Queue(maxsize=1)
        self.stop=threading.Event()
        self.commit=CanaryCommit(accepted,prove,self._end,emit,packet_limit=limit+1,clock=clock)
        self.end_child=end_child
        self.reader=threading.Thread(target=self._read,args=(read_stream,limit),daemon=True)
        self.reader.start()
    def _end(self):
        self.stop.set()
        self.end_child()  # close Job and pipe; cancels any waiting read
    def _read(self,pipe,limit):
        while not self.stop.is_set():
            try:item=read_packet(pipe,limit)
            except (EOFError,ValueError,OSError) as exc:
                item=exc
            while not self.stop.is_set():
                try:self.q.put(item,timeout=.025);break
                except queue.Full:continue
            if isinstance(item,Exception):return
    def close(self):self.commit.close()
    def deliver(self,timeout=.25,*,force_key=False):
        try:
            left=self.commit.deadline-self.clock()
            if self.stop.is_set() or left<=0:
                raise TimeoutError("Private pilot closed or expired")
            try:unit=self.q.get(timeout=min(timeout,left,.25))
            except queue.Empty:raise TimeoutError("Private child stalled")
            if isinstance(unit,Exception):raise unit
            age=self.now_ns()-unit.ready_ns
            if not 0<=age<=self.max_age_ns:
                raise PermissionError("Private packet is stale or untrusted")
            self.commit.commit(self.commit.accepted,unit.seq,unit.pts,unit.body,key_requested=force_key)
        except BaseException:
            self.close()
            raise

def launch_for_accepted(one_shot,accepted,live,spawn,*,prove,emit,now_ns=None):
    """Hook after real host AUTH/START only; caller owns Job creation and TLS."""
    if not one_shot.claim(accepted,live):return None
    if not prove(accepted):raise PermissionError("Canary lost authorization before Job")
    child_pipe,end_child=spawn(accepted)
    try:
        return ParentPipe(accepted,read_stream=child_pipe,prove=prove,end_child=end_child,
            emit=emit,clock=one_shot.clock,now_ns=now_ns)
    except BaseException:
        end_child()
        raise
