"""Normal port/session gate checks, all control/TLS and capture synthetic."""
import io,sys,threading,unittest
from unittest.mock import patch
from pathlib import Path
from types import SimpleNamespace as N
here=Path(__file__).resolve().parent
runtime=here.parent
sys.path.append(str(runtime))
from guarded_normal_offer_pilot import ProductionGpu, SingleSessionClaim
from normal_59713_host import stream,LOCAL_PORT,ORIENTATION
from synthetic_host import START,START_1823,record
from usb_monitor_host import AUTH
class T:
    def __init__(self,start=START_1823,mode=0):
        self.rd=io.BytesIO(record(AUTH,b'a'*32)+record(START,start)+record(ORIENTATION,bytes([mode])))
        self.sent=[]
    def pending(self):return 1
    def getpeername(self):return '127.0.0.1',45
    def settimeout(self,_):pass
    def recv(self,n):return self.rd.read(n)
    def sendall(self,b):self.sent.append(b[0])
class A:
    def __init__(self,good=True):self.good=good
    def challenge(self):return b'n'*32
    def verify(self,b):return self.good and b==b'a'*32
class DefaultReached(Exception):pass
from gpu_orientation_contract import SwitchGPU
from request_key_reset_contract import Packet,ResetGate
from time import monotonic_ns
from synthetic_host import VIDEO
class NATIVE_Fixture(unittest.TestCase):
 def test_one_auth_one_tls_and_no_gdi(self):
  target=(1,2,3)
  landscape=N(target=target,mode=(1920,1200,4,2500,0,1,1))
  portrait=N(target=target,mode=(1200,1920,4,2500,0,2,1))
  boot=N(target=target,mode=(1920,1080,4,2500,0,1,1))
  events=[];current=[boot];transport=T();seen=[]
  def rotate(axis):
   if seen:self.assertEqual(events[-1],("quiesce",seen[-1]))
   current[0]=portrait if axis else landscape
   return current[0]
  def auth(**kw):
   self.assertIs(kw["tls"],transport)
   a=kw["axis"];seen.append(a)
   self.assertEqual(kw["expected"],current[0])
   gate=ResetGate(lambda:True,lambda _:None,lambda k,data:transport.sendall(record(VIDEO,bytes([k])+data)),lambda:None,
       accept_pts=kw["accept_pts"])
   gate.deliver(Packet(0,0,len(seen),monotonic_ns(),b"\x00\x00\x00\x01\x67a\x00\x00\x00\x01\x68b\x00\x00\x00\x01\x65c"))
   kw["first_committed"]()
   try:
    if len(seen)<3:raise SwitchGPU(1-a)
    return 1
   finally:events.append(("quiesce",a))
  def no_gdi(*_):raise AssertionError("GDI invoked")
  with patch("normal_59713_host.discovery",side_effect=lambda:current[0]):
   n=stream(transport,A(),b"x"*16,no_gdi,None,stable_capture=True,overlap_offer=boot,
           orientation_factory=lambda:N(rotate=rotate,stable=lambda:True,restore=lambda:events.append(("restore",))),
           isolated_pilot=N(after_auth=auth),owned_factory=no_gdi)
  self.assertEqual(n,1);self.assertEqual(seen,[0,1,0]);self.assertEqual(transport.sent.count(VIDEO),3)
  self.assertEqual(events[-1],("restore",))
 def test_direct_authenticated_native_portrait_from_boot(self):
  from active_session import fit_capture
  from gpu_orientation_contract import select_gpu_profile
  boot=N(target=(1,2,3),mode=(1920,1080,4,2500,0,1,1))
  portrait=N(target=boot.target,mode=(1200,1920,4,2500,0,2,1))
  wire=T(mode=1); called=[]; events=[]
  def rotate(axis):
   self.assertEqual(axis,1);events.append("portrait_bound");return portrait
  def gpu(**kw):
   g=fit_capture(kw["expected"].mode)
   self.assertEqual(select_gpu_profile(kw["axis"],kw["expected"].mode)[1],(g.width,g.height))
   self.assertEqual((g.width,g.height),(1200,1920))
   self.assertIs(kw["tls"],wire)
   self.assertIs(kw["expected"],portrait)
   self.assertEqual(kw["axis"],1)
   self.assertIsNone(kw["switch_deadline"])
   called.append(kw["expected"])
   return 1
  def no_gdi(*_):self.fail("unexpected GDI")
  with patch("normal_59713_host.discovery",return_value=portrait):
   n=stream(wire,A(),b"x"*16,no_gdi,None,stable_capture=True,overlap_offer=boot,
    orientation_factory=lambda:N(rotate=rotate,stable=lambda:True,restore=lambda:events.append("restored")),
    owned_factory=no_gdi,isolated_pilot=N(after_auth=gpu))
  self.assertEqual(n,1)
  self.assertEqual(called,[portrait])
  self.assertEqual(events,["portrait_bound","restored"])
 def test_existing_setup_registers_gpu_without_extra_arguments(self):
  import runpy
  window=here.parent
  entry=window/"dysland_usb_offer.pyw"
  setup=(window/"setup.ps1").read_text(encoding="utf-8-sig")
  self.assertIn("'dysland_usb_offer.pyw'",setup)
  self.assertIn("$argsText='-B",setup)
  invoke=runpy.run_path
  with patch("runpy.run_path") as child,patch.object(sys,"argv",[str(entry)]):
   invoke(str(entry),run_name="__main__")
  child.assert_called_once_with(str(here/"dysland_usb_startup_production.pyw"),run_name="__main__")
  with patch("runpy.run_path") as child,patch.object(sys,"argv",[str(entry),"unexpected"]):
   with self.assertRaises(SystemExit):invoke(str(entry),run_name="__main__")
  child.assert_not_called()
if __name__=="__main__":unittest.main()
