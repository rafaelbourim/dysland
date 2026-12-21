"""Lab protocol v2: one typed decoder-refresh control, one bounded AVC stream."""
import queue,struct,threading
from dataclasses import dataclass
from time import monotonic,monotonic_ns
from private_avc_pipe import read_exact,MAX_PAYLOAD,MAX_PACKETS
from request_key_reset_contract import Packet,ResetGate
H=struct.Struct('!4sIIQQI')
CTRL=struct.Struct('!cI')
def encode(p):
    if (type(p) is not Packet or not 0<=p.generation<MAX_PACKETS or not 0<=p.seq<MAX_PACKETS
        or not 0<=p.pts<2**63 or not 0<p.ready_ns<2**63 or not 1<=len(p.data)<=MAX_PAYLOAD):
        raise PermissionError('bad v2 unit')
    return H.pack(b'DSW2',p.generation,p.seq,p.pts,p.ready_ns,len(p.data))+p.data
@dataclass(frozen=True)
class Idle:
    generation:int
    next_seq:int
    ready_ns:int
def encode_idle(g,s,ns):
    if not (0<=g<MAX_PACKETS and 0<=s<MAX_PACKETS and 0<ns<2**63):raise PermissionError("bad idle marker")
    return H.pack(b'DSH2',g,s,0,ns,0)
def decode(out):
    magic,g,s,pts,ns,n=H.unpack(read_exact(out,H.size))
    if magic==b'DSH2':
        if pts or n or g>=MAX_PACKETS or s>=MAX_PACKETS or not 0<ns<2**63:raise PermissionError("bad idle marker")
        return Idle(g,s,ns)
    if magic!=b'DSW2' or not 0<=g<MAX_PACKETS or not 0<=s<MAX_PACKETS or not 0<=pts<2**63 or not 0<ns<2**63 or not 1<=n<=MAX_PAYLOAD:
        raise PermissionError('bad v2 header')
    return Packet(g,s,pts,ns,read_exact(out,n))
def refresh(g):
    if type(g) is not int or not 1<=g<MAX_PACKETS:raise PermissionError('invalid refresh generation')
    return CTRL.pack(b'R',g)
def pull_refresh(stream,current):
    kind,g=CTRL.unpack(read_exact(stream,CTRL.size))
    if kind!=b'R' or not 1<=g<MAX_PACKETS or g!=current+1:raise PermissionError('invalid reset control')
    return g
class ResetPipe:
    def __init__(self,out,control,end,prove,emit,*,hard_inactivity=.65, progress=None, soft_grace=None, accept_pts=None):
        if not 0<hard_inactivity<=.65:raise ValueError("bounded inactivity required")
        self.hard_inactivity=hard_inactivity
        self.last_valid=None
        if soft_grace is not None and not hard_inactivity < soft_grace <= 1.40:
            raise ValueError("bounded same-epoch grace required")
        self.progress=progress;self.soft_grace=soft_grace;self.graced=False
        self.queue_ms=[];self.wait_ms=[];self.q=queue.Queue(maxsize=1)
        self.stop=threading.Event()
        self.ended=False
        self.first=True
        self.sent=0
        self.reset_at=None
        self.reset_durations=[]
        self.discards=0
        def request(g):
            if self.reset_at is None:self.reset_at=monotonic()
            control.write(refresh(g));control.flush()
        def commit(key,data):
            if self.reset_at is not None:
                self.reset_durations.append(monotonic()-self.reset_at)
                self.reset_at=None
            emit(key,data);self.first=False;self.sent+=1
        self.gate=ResetGate(prove,request,commit,self._end,accept_pts=accept_pts)
        self.end=end
        threading.Thread(target=self._read,args=(out,),daemon=True).start()
    def _end(self):
        if not self.ended:
            self.ended=True;self.stop.set();self.end()
    def close(self):self.gate.stop()
    def _read(self,out):
        while not self.stop.is_set():
            try:p=decode(out)
            except Exception as exc:p=exc
            arrived=monotonic()
            while not self.stop.is_set():
                try:self.q.put((p,arrived),timeout=.020);break
                except queue.Full:pass
            if isinstance(p,Exception):break
    def remaining(self,now):
        if self.last_valid is None:return .25
        elapsed=now-self.last_valid
        if elapsed>=self.hard_inactivity and not self.graced and self.soft_grace is not None:
            if self.progress is not None and self.progress.fresh(self.last_valid,now):
                self.graced=True
        limit=self.soft_grace if self.graced else self.hard_inactivity
        if elapsed>=limit:raise TimeoutError("v2 child liveness missing hard")
        return min(.05 if self.gate.pending is not None else .20,max(.003,limit-elapsed))
    def deliver(self,force_key=False,once_waiting=None):
        try:
            if force_key and not self.first:self.gate.key_request()
            while True:
                self.gate.guard()
                if self.gate.pending is not None and once_waiting is not None and once_waiting():self.gate.key_request()
                try:began=monotonic();a,arrived=self.q.get(timeout=self.remaining(began))
                except queue.Empty:
                    if self.gate.pending is not None:continue
                    if self.last_valid is None:raise TimeoutError("first AVC unavailable after boot")
                    # A short scheduling gap is not a still image and not a hang.
                    # Re-prove during silence; no network heartbeat or video emitted here.
                    self.gate.guard()
                    self.remaining(monotonic())
                    continue
                self.wait_ms.append(1000*(monotonic()-began))
                self.queue_ms.append(1000*(monotonic()-arrived))
                if isinstance(a,Exception):raise a
                self.remaining(monotonic())
                if type(a) is Idle:
                    if self.first or not 0<=monotonic_ns()-a.ready_ns<=150_000_000:
                        raise PermissionError("idle marker expired or before first frame")
                    self.gate.guard()
                    if self.gate.pending is not None:
                        if a.generation not in (self.gate.generation,self.gate.pending):
                            raise PermissionError("idle wrong reset generation")
                        continue
                    if (a.generation,a.next_seq)!=(self.gate.generation,self.gate.next_seq):
                        raise PermissionError("idle wrong AVC generation or sequence")
                    self.last_valid=monotonic();self.graced=False
                    return "idle"
                if self.gate.deliver(a):
                    self.last_valid=monotonic();self.graced=False
                    return "video"
                self.discards+=1
        except BaseException:
            self.close();raise
