from pathlib import Path
import contextlib,sys,unittest
root=Path(sys.argv[1])
sys.path.insert(0,str(root))
from test_usb_monitor_host import UsbFixture,UsbHost
from dysland_usb import stream
from monitor_pair_v2 import PairAttempt
from synthetic_host import VIDEO,MAX_FRAME,read_record,record,HELLO,START,START_1823
class Direct(UsbFixture):
 def _serve(self):
  try:
   raw,_=self.socket.accept()
   with raw,self.tls.wrap_socket(raw,server_side=True) as tls:
    stream(tls,self.attempt,bytes.fromhex(self.host_id),self.source,5)
  except (OSError,ValueError,EOFError) as e:
   self.problem=type(e).__name__
class DirectTest(UsbHost):
 def test_entry_two_frames(self):
  with Direct() as server:
   server.attempt=PairAttempt(bytes.fromhex(server.host_id))
   first,second=self.client(server,True)
  assert first[0]==1 and second[0]==0 and first!=second and server.opened==1
 def test_entry_auth_failure_no_source(self):
  with Direct() as server:
   server.attempt=PairAttempt(bytes.fromhex(server.host_id))
   self.client(server,False)
  assert server.opened==0 and server.problem=='PermissionError'
suite=unittest.defaultTestLoader.loadTestsFromNames(['test_usb_monitor_host','test_amyuni_provenance','test_windows_monitor_module'])
suite.addTests(unittest.defaultTestLoader.loadTestsFromTestCase(DirectTest))
sys.exit(not unittest.TextTestRunner(verbosity=2).run(suite).wasSuccessful())
