import unittest
from types import SimpleNamespace as N
from gpu_orientation_contract import *
class Refused(OSError):pass
class T(unittest.TestCase):
 def setUp(self):
  self.land=N(target=1,mode=(1920,1200));self.port=N(target=1,mode=(1200,1920))
  self.calls=[];self.now=0
 def setup(self,run,rotate,validate=lambda a,t:True):
  return run_gpu_epochs(initial=self.land,axis=0,run_epoch=run,rotate=rotate,refused=Refused,
      validate=validate,allowed=lambda:True,notify=lambda *x:self.calls.append(x),clock=lambda:self.now)
 def test_quiesce_switch_resume_and_pts(self):
  def run(target,axis,deadline,commit,ready):
   self.calls.append(("open",axis))
   if axis==0:
    try:commit(10);raise SwitchGPU(1)
    finally:self.calls.append(("closed",axis))
   self.assertEqual(deadline,8);commit(11);ready();return 1
  def rotate(a):
   self.assertEqual(self.calls[-1],("closed",0));return self.port
  self.assertEqual(self.setup(run,rotate),1)
  self.assertEqual(self.calls[-1],("open",1))
 def test_refused_preserves_previous_and_has_finite_budget(self):
  def run(target,axis,*rest):
   self.assertEqual(target,self.land);self.now+=4;raise SwitchGPU(1)
  def rejected(a):raise Refused()
  with self.assertRaisesRegex(TransitionDenied,"scope_revoked"):self.setup(run,rejected)
  self.assertEqual(self.calls.count(("gpu_rotation_refused","last_gpu_axis_preserved")),2)
 def test_wrong_target_denied_without_opening_new_epoch(self):
  def rotate(a):return N(target=2,mode=(1200,1920))
  def run(*_):raise SwitchGPU(1)
  with self.assertRaisesRegex(TransitionDenied,"unproven"):self.setup(run,rotate)
 def test_stale_pts_and_profile(self):
  self.assertEqual(select_gpu_profile(1,self.port.mode)[1],(1200,1920))
  with self.assertRaises(TransitionDenied):select_gpu_profile(1,self.land.mode)
  def run(target,axis,deadline,commit,ready):
   commit(10)
   raise SwitchGPU(1)
  with self.assertRaisesRegex(TransitionDenied,"timestamp"):self.setup(run,lambda _:self.port)
 def test_acquire_recovery_exact_once_without_tls_write(self):
  stage=[("acquire",False,4,1401)]
  reason="child_liveness_missing_hard"
  self.assertTrue(recoverable_acquire(reason,1,False,stage,lambda:True))
  self.assertFalse(recoverable_acquire(reason,1,True,stage,lambda:True))
  self.assertFalse(recoverable_acquire(reason,0,False,stage,lambda:True))
  self.assertFalse(recoverable_acquire(reason,1,False,stage,lambda:False))
  self.assertFalse(recoverable_acquire(reason,1,False,[("encode",False,1,1401)],lambda:True))
  self.assertFalse(recoverable_acquire("peer_closed",1,False,stage,lambda:True))
  seen=[]
  def run(target,axis,deadline,commit,ready):
   seen.append((target,axis,deadline))
   commit(len(seen))
   raise RecoverGpu(1)
  with self.assertRaisesRegex(TransitionDenied,"recovery_refused"):self.setup(run,lambda _:self.fail("mode changed"))
  self.assertEqual(seen,[(self.land,0,None),(self.land,0,8)])
unittest.main()
