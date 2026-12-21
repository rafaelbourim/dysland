"""One normal authenticated USB offer selection, never used by installed worker."""
import threading,time
from isolated_usb_idle_pilot import IsolatedPilot, CanaryEnded
import ctypes as c

def cpu_sample():
    values=[c.c_ulonglong() for _ in range(3)]
    if not c.windll.kernel32.GetSystemTimes(*map(c.byref,values)):return None
    return [x.value for x in values]

def load(a,b):
    if not a or not b:return None
    total=sum(b[1:])-sum(a[1:])
    return round(100*(1-(b[0]-a[0])/total),1) if total else None

def ready(samples):
    return len(samples)==8 and max(samples)<85 and sum(samples)/len(samples)<=66

class SingleSessionClaim:
    """Per-authenticated-session permit, not a global one-shot."""
    def __init__(self):
        from authenticated_canary_commit_fixture import Accepted
        self.accepted=Accepted
        self.claimed=False
    def armed(self):return not self.claimed
    def claim(self,accepted,allowed):
        if self.claimed or type(accepted) is not self.accepted or not allowed():return False
        self.claimed=True
        return True

class ProductionGpu:
    def __init__(self,report,*,clock=time.monotonic,pilot_factory=IsolatedPilot):
        self.report,self.clock,self.pilot_factory=report,clock,pilot_factory
        self.samples=[]
        self.cooldown=0
        self.saturated_at=None
        self.overload=False
    def watch(self,stop):
        prev=cpu_sample()
        while not stop.wait(1):
            now=cpu_sample();v=load(prev,now);prev=now
            self.samples=[] if v is None else (self.samples+[v])[-8:]
            now=self.clock()
            self.saturated_at=(now if self.saturated_at is None else self.saturated_at) if v is None or v>=97 else None
            self.overload=self.saturated_at is not None and now-self.saturated_at>=2
    def after_auth(self,**kw):
        continuation=kw.get("switch_deadline")
        if continuation is None:
            if self.clock()<self.cooldown or not ready(self.samples) or self.overload:
                self.report("gpu_unavailable","cooldown" if self.clock()<self.cooldown else "cpu_headroom")
                return None
        elif self.clock()>=continuation or self.overload or not kw["allowed"]():
            self.report("gpu_unavailable","continuation_budget_or_sustained_cpu")
            return None
        original_allowed=kw["allowed"]
        kw["allowed"]=lambda:not self.overload and original_allowed()
        engine=self.pilot_factory(startup_budget=4)
        engine.one_shot=SingleSessionClaim()
        try:
            return engine.after_auth(**kw)
        except CanaryEnded:
            self.cooldown=self.clock()+90
            raise

def production_gpu(report, stop):
    gate=ProductionGpu(report)
    threading.Thread(target=gate.watch,args=(stop,),daemon=True).start()
    return gate
