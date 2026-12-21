"""Private diagnostic-only producer stages; no auth or frame authority."""
import re,threading,time
from collections import deque
STAGES=('proof','acquire','no_fresh','convert','encode','pipe')
RX=re.compile(rb'^WGC_PROGRESS ([a-z_]+) ([01]) (\d{1,12}) (\d{1,22})\r?\n$')
class Progress:
    def __init__(self,alive, *, clock=time.monotonic_ns):
        self.alive=alive;self.clock=clock
        self.events=deque(maxlen=20);self.lock=threading.Lock()
    def observe(self,line):
        m=RX.fullmatch(line)
        if not m:return False
        a,done,seq,ns=m.groups()
        stage=a.decode('ascii');value=int(ns);now=self.clock()
        if stage not in STAGES or not 0<=now-value<2_000_000_000:return False
        with self.lock:
            if self.events and value<=self.events[-1][3]:return False
            self.events.append((stage,bool(int(done)),int(seq),value))
        return True
    def fresh(self,last,now):
        if not self.alive():return False
        with self.lock:
            return bool(self.events and last-.10<=self.events[-1][3]/1e9<=now
                        and now-self.events[-1][3]/1e9<1.40)
    def snapshot(self):
        now=self.clock()
        with self.lock:
            return [(stage,done,seq,round((now-stamp)/1e6,1)) for stage,done,seq,stamp in list(self.events)[-8:]]
