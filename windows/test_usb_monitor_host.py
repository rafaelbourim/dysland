import os
from contextlib import contextmanager
from hashlib import sha256
from pathlib import Path
import secrets,socket,ssl,unittest

from display_provider import SyntheticProvider
from monitor_pair_v2 import PairAttempt,response
from synthetic_host import HostFixture,HELLO,START,START_1823,VIDEO
from synthetic_host import record,read_record,MAX_FRAME
from usb_monitor_host import serve_authenticated,AUTH,AUTHENTICATED

OPENSSL=Path(os.environ.get('DYSLAND_TEST_OPENSSL') or Path(os.environ.get('ProgramFiles','C:/Program Files'))/'Git'/'usr'/'bin'/'openssl.exe')
class Lease(SyntheticProvider):
    def still_valid(self): return True

class UsbFixture(HostFixture):
    def __init__(self):
        super().__init__(OPENSSL)
        self.opened=0
    @contextmanager
    def source(self):
        self.opened+=1
        yield Lease()
    def _serve(self):
        try:
            raw,_=self.socket.accept()
            with raw,self.tls.wrap_socket(raw,server_side=True) as tls:
                serve_authenticated(tls,self.attempt,bytes.fromhex(self.host_id),self.source,limit=2)
        except (OSError,ValueError,EOFError) as e:
            self.problem=type(e).__name__

class UsbHost(unittest.TestCase):
    def client(self,host,correct):
        ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        ctx.check_hostname=False
        ctx.verify_mode=ssl.CERT_NONE
        identity,secret=host.attempt.local_offer()
        with socket.create_connection(("127.0.0.1",host.port),timeout=3) as raw,ctx.wrap_socket(raw,server_hostname="127.0.0.1") as tls:
            if not secrets.compare_digest(sha256(tls.getpeercert(binary_form=True)).hexdigest(),host.pin):raise ValueError("wrong pin")
            hello=read_record(tls,{HELLO:(1,256)})[1].split(b"\n")
            self.assertEqual(hello[:2],[b"2",identity.hex().encode()])
            tls.sendall(record(AUTH,response(secret if correct else bytes(32),identity,bytes.fromhex(hello[3].decode()))))
            if not correct:
                with self.assertRaises(EOFError):read_record(tls,{AUTHENTICATED:(1,1)})
                return None
            self.assertEqual(read_record(tls,{AUTHENTICATED:(1,1)})[1],b"\1")
            tls.sendall(record(START,START_1823))
            return [read_record(tls,{VIDEO:(2,MAX_FRAME)})[1] for _ in range(2)]
    def test_pinned_authenticated_video(self):
        with UsbFixture() as host:
            host.attempt=PairAttempt(bytes.fromhex(host.host_id))
            result=self.client(host,True)
        self.assertEqual(host.opened,1)
        self.assertIsNone(host.problem)
        self.assertTrue(all(v[0]==1 for v in result))
        self.assertNotEqual(*result)
    def test_wrong_proof_never_opens_provider(self):
        with UsbFixture() as host:
            host.attempt=PairAttempt(bytes.fromhex(host.host_id))
            self.client(host,False)
        self.assertEqual(host.opened,0)
        self.assertEqual(host.problem,"PermissionError")
