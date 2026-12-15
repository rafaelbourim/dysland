from pathlib import Path
import sys,ssl,socket,secrets,unittest
from hashlib import sha256
from contextlib import contextmanager
sys.path.insert(0,sys.argv[1])
from test_usb_monitor_host import UsbFixture,Lease
from dysland_usb import stream,ORIENTATION
from monitor_pair_v2 import PairAttempt,response
from synthetic_host import record,read_record,HELLO,START,START_1823,VIDEO,MAX_FRAME
from usb_monitor_host import AUTH,AUTHENTICATED
class RotateFixture(UsbFixture):
 def __init__(self):
  super().__init__();self.events=[]
 @contextmanager
 def mode_source(self,target):
  self.events.append(("open",target))
  try:yield Lease()
  finally:self.events.append(("close",target))
 def _serve(self):
  host=self
  class Controller:
   def rotate(self,mode):host.events.append(("rotate",mode));return mode
   def stable(self):return True
   def restore(self):host.events.append(("restore",None));return True
  try:
   raw,_=self.socket.accept()
   with raw,self.tls.wrap_socket(raw,server_side=True) as tls:
    stream(tls,self.attempt,bytes.fromhex(self.host_id),lambda:self.mode_source(-1),4,
           orientation_factory=Controller,owned_factory=self.mode_source)
  except (EOFError,OSError) as e:self.problem=type(e).__name__
class Protocol(unittest.TestCase):
 def test_auth_rotate_before_first_frame_then_close_old_before_rebind(self):
  with RotateFixture() as host:
   host.attempt=PairAttempt(bytes.fromhex(host.host_id))
   ident,secret=host.attempt.local_offer()
   ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT);ctx.check_hostname=False;ctx.verify_mode=ssl.CERT_NONE
   with socket.create_connection(('127.0.0.1',host.port),timeout=3) as raw,ctx.wrap_socket(raw,server_hostname='127.0.0.1') as tls:
    self.assertTrue(secrets.compare_digest(sha256(tls.getpeercert(binary_form=True)).hexdigest(),host.pin))
    hello=read_record(tls,{HELLO:(1,256)})[1].split(b'\n')
    self.assertEqual(hello[2],b'Dysland Monitor USB;rotate-v1')
    self.assertEqual(host.events,[])
    tls.sendall(record(AUTH,response(secret,ident,bytes.fromhex(hello[3].decode()))))
    self.assertEqual(read_record(tls,{AUTHENTICATED:(1,1)})[1],b'\1')
    tls.sendall(record(START,START_1823)+record(ORIENTATION,b'\1'))
    self.assertEqual(read_record(tls,{VIDEO:(2,MAX_FRAME)})[1][0],1)
    tls.sendall(record(ORIENTATION,b'\0'))
    self.assertEqual(read_record(tls,{VIDEO:(2,MAX_FRAME)})[1][0],1)
  self.assertEqual(host.events,[('rotate',1),('open',1),('close',1),('rotate',0),('open',0),('close',0),('restore',None)])
unittest.main(argv=[sys.argv[0]],verbosity=2)
