import os
from pathlib import Path
import unittest
from unittest.mock import patch

from active_session import CaptureOffer, LocalBurstSession, fit_capture, open_capture
from display_provider import FrameGeometry,SyntheticProvider
from synthetic_host import HostFixture,connect_owned

class SyntheticLease(SyntheticProvider):
    def still_valid(self):return True

class Session(unittest.TestCase):
    def test_geometry_no_stretch(self):
        self.assertEqual(fit_capture((1024,768)),FrameGeometry(960,720))
        self.assertEqual(fit_capture((1920,1080)),FrameGeometry(1280,720))
        with self.assertRaises(ValueError):fit_capture((1025,1023))

    def test_no_capture_without_revalidated_offer(self):
        offer=CaptureOffer((0,1,1),(1024,768),FrameGeometry(960,720))
        with self.assertRaises(PermissionError):open_capture(offer)
        with patch('active_session.discovery',return_value=None):
            with self.assertRaises(PermissionError):open_capture(offer,confirmation=True)

    def test_synthetic_media_foundation_pinned_wire(self):
        session=LocalBurstSession(SyntheticLease())
        def encoded(index):
            result=session.video_records(1,force_key=index==1)[0]
            self.assertEqual(result[0],3)
            self.assertEqual(result[5],1)
            return result[6:]
        with HostFixture(Path(os.environ.get('DYSLAND_TEST_OPENSSL') or Path(os.environ.get('ProgramFiles','C:/Program Files'))/'Git'/'usr'/'bin'/'openssl.exe'),owned_frames=encoded) as host:
            first,second=connect_owned(host,host.pin)
        self.assertGreater(len(first),30)
        self.assertGreater(len(second),30)
        self.assertNotEqual(first,second)
        self.assertEqual(host.results['input_applied'],0)
        self.assertIsNone(host.problem)
