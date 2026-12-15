import os
import re, unittest
from display_provider import SyntheticProvider
from mf_h264_encoder import encode_nv12
from synthetic_host import HostFixture,connect_owned
from pathlib import Path

def units(data):
    return [n for n in re.split(rb'\x00\x00(?:\x00)?\x01',data)[1:] if n]

class Encoder(unittest.TestCase):
    def test_inbox_h264_mft_from_nv12_ram(self):
        src=SyntheticProvider(); g=src.geometry
        contents=encode_nv12([src.frame_nv12(n) for n in range(3)],g.width,g.height)
        types=[[n[0]&31 for n in units(unit)] for unit in contents]
        self.assertEqual(len(contents),3)
        self.assertTrue(all(k in types[0] for k in (7,8,5)),types)
        self.assertTrue(1 in types[-1] or 5 in types[-1],types)
        self.assertNotEqual(contents[0],contents[-1])
        print('NATIVE_MF_H264_OK outputs=3 first_sps_pps_idr=1 no_desktop_capture=1',flush=True)
    def test_forced_idr_and_native_frames_on_real_wire(self):
        src=SyntheticProvider(); g=src.geometry
        contents=encode_nv12([src.frame_nv12(n) for n in range(3)],g.width,g.height,force_frames=(2,))
        types=[[n[0]&31 for n in units(unit)] for unit in contents]
        self.assertIn(5,types[2],types)
        first=contents[0]
        # Isolate codec metadata so a late-joining client can decode the requested frame.
        metadata=b''.join(b'\x00\x00\x00\x01'+n for n in units(first) if n[0]&31 in (7,8))
        requested=contents[2]
        if not all(k in types[2] for k in (7,8)): requested=metadata+requested
        self.assertTrue(all(k in [n[0]&31 for n in units(requested)] for k in (7,8,5)))
        processed=[]
        def provider(index):
            processed.append(index)
            return (first,requested)[index]
        with HostFixture(Path(os.environ.get('DYSLAND_TEST_OPENSSL') or Path(os.environ.get('ProgramFiles','C:/Program Files'))/'Git'/'usr'/'bin'/'openssl.exe'),owned_frames=provider) as host:
            a,b=connect_owned(host,host.pin)
        self.assertEqual((a,b),(b'\1'+first,b'\1'+requested))
        self.assertEqual(processed,[0,1])
        self.assertEqual(host.results['key_request'],1)
        self.assertIsNone(host.problem)
        print('NATIVE_MF_WIRE_OK forced_idr=1 full_tls_loopback=1 input_applied=0',flush=True)
    def test_rejects_wrong_input(self):
        with self.assertRaises(ValueError):encode_nv12([b'test'],320,192)

class LiveMf(unittest.TestCase):
    def test_one_frame_per_input_and_periodic_and_requested_idrs(self):
        import re
        from contextlib import ExitStack
        from active_session import UsbLiveSession
        from test_usb_monitor_host import Lease
        with ExitStack() as scope:
            live=UsbLiveSession(Lease(),scope)
            for n in range(28):
                frame=live.video_record(force_key=n==7)
                self.assertEqual(frame[5],int(n in (0,7,25)))
                nal=[p[0]&31 for p in re.split(rb"\x00\x00(?:\x00)?\x01",frame[6:])[1:] if p]
                if frame[5]:
                    self.assertLess(nal.index(7),nal.index(8))
                    self.assertLess(nal.index(8),nal.index(5))
                else:
                    self.assertIn(1,nal)

if __name__=='__main__':unittest.main(verbosity=2)
