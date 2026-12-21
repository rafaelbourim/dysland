"""Number-only private child startup readiness gate. Not a capture runner."""
from dataclasses import dataclass
@dataclass
class BootBudget:
    born:float
    hard:float=3.8
    init:float=3.0
    frame:float=.8
    stage:str='job_started'
    ready:float|None=None
    allowed_stages=('child_python','exact_target','opening_backend','backend_ready')
    def observe(self,event,now):
        if event not in self.allowed_stages:return False
        if now<self.born or now>=self.deadline():return False
        idx=self.allowed_stages.index(event)
        if self.stage=='job_started':
            if idx!=0:return False
        elif idx!=self.allowed_stages.index(self.stage)+1:return False
        self.stage=event
        if event=='backend_ready':self.ready=now
        return True
    def deadline(self):
        return min(self.born+self.hard,self.born+self.init if self.ready is None else self.ready+self.frame)
    def expired(self,now):return now>=self.deadline()
if __name__=='__main__':
    import unittest
    class Test(unittest.TestCase):
        def test_cold_start_seen_independently_from_first_frame(self):
            b=BootBudget(0)
            self.assertTrue(b.observe('child_python',.6));self.assertTrue(b.observe('exact_target',.7))
            self.assertTrue(b.observe('opening_backend',.71));self.assertTrue(b.observe('backend_ready',2.6))
            self.assertFalse(b.expired(3.3));self.assertTrue(b.expired(3.41))
        def test_stall_and_spoofed_stage_never_extend(self):
            b=BootBudget(0)
            self.assertFalse(b.observe('backend_ready',1))
            self.assertFalse(b.observe('unstructured stderr from a DLL',2.3))
            self.assertTrue(b.expired(3.0))
        def test_dup_or_reorder_does_not_extend(self):
            b=BootBudget(0)
            for event,n in zip(b.allowed_stages,(1,1.2,1.25,2.9)):self.assertTrue(b.observe(event,n))
            self.assertFalse(b.observe('backend_ready',3.3))
            self.assertTrue(b.expired(3.7))
    unittest.main()
