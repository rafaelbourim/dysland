import os
import ctypes as c
from pathlib import Path
from types import SimpleNamespace
from unittest import TestCase
from display_inventory import Path as DisplayPath, INDIRECT_VIRTUAL
from display_provider import FrameGeometry
from windows_monitor_module import BoundDisplaySource
from gdi_display_source import Gdi, Dib, GdiDisplayProvider, bgra_to_nv12
from mf_h264_encoder import encode_nv12
from fast_nv12 import LocalNv12
from synthetic_host import HostFixture, connect_owned

class MemoryGdi:
    def __init__(self,geometry):
        self.g=Gdi()
        self.source=Dib(self.g,geometry)
        self.width,self.height=geometry.width,geometry.height
        self.closed=0; self.open_names=[];self.blit_count=0
        self.paint(bytes([0,0,255,255]))
    def paint(self,pixel):
        data=pixel*(self.width*self.height)
        c.memmove(self.source.ptr,data,len(data))
    def open_source(self,name):
        self.open_names.append(name);return self.source.dc
    def dimensions(self,dc):
        assert dc==self.source.dc
        return (self.width,self.height)
    def DeleteDC(self,dc):
        if dc==self.source.dc:
            self.source.close();self.closed+=1
        else:
            return self.g.DeleteDC(dc)
    def BitBlt(self,*args):
        self.blit_count+=1
        return self.g.BitBlt(*args)
    def __getattr__(self,name):return getattr(self.g,name)

class GdiCapture(TestCase):
    def test_normalization(self):
        self.assertEqual(bgra_to_nv12(bytes([0,0,255,0])*4,2,2),bytes([63]*4+[102,240]))
        self.assertEqual(bgra_to_nv12(bytes([255]*4)*4,2,2),bytes([235]*4+[128,128]))
        with self.assertRaises(ValueError):bgra_to_nv12(b'',2,2)

    def test_gdi_copy_bound_frame_to_native_encoder_and_tls(self):
        mode=FrameGeometry(64,64)
        g=MemoryGdi(mode)
        row=DisplayPath((1,2,3),(2,4,6),INDIRECT_VIRTUAL,True)
        name=r'\\.\DISPLAY9'
        def source_name(_):return name
        def target_name(_):return 'test-owned-virtual-identity'
        def factory(binding):return GdiDisplayProvider(binding,backend=g,converter_factory=LocalNv12)
        try:
            with BoundDisplaySource(row.target,mode,factory, user_confirmed=True,
                     paths=lambda:[row],source_name=source_name,target_name=target_name) as provider:
                first=provider.frame_nv12(0)
                self.assertEqual(first[:mode.width*mode.height],bytes([63])*(mode.width*mode.height))
                g.paint(bytes([255,0,0,255]))
                second=provider.frame_nv12(1)
                self.assertEqual(second[:mode.width*mode.height],bytes([32])*(mode.width*mode.height))
                frames=encode_nv12([first,second],mode.width,mode.height,force_frames=(1,))
            self.assertEqual(g.blit_count,2);self.assertEqual(g.open_names,[name]);self.assertEqual(g.closed,1)
            with HostFixture(Path(os.environ.get('DYSLAND_TEST_OPENSSL') or Path(os.environ.get('ProgramFiles','C:/Program Files'))/'Git'/'usr'/'bin'/'openssl.exe'),owned_frames=frames.__getitem__) as host:
                got=connect_owned(host,host.pin)
            self.assertEqual(got,tuple(b'\1'+frame for frame in frames))
            self.assertEqual(host.results['input_applied'],0)
            self.assertIsNone(host.problem)
        finally:
            g.source.close()

    def test_downsample_preserves_target_aspect_and_frame_color(self):
        mode=FrameGeometry(64,64); native=FrameGeometry(128,128); g=MemoryGdi(native)
        try:
            provider=GdiDisplayProvider(SimpleNamespace(name='fixture',geometry=mode),backend=g,native_geometry=native)
            try: self.assertEqual(provider.frame_nv12(0)[:4096],bytes([63])*4096)
            finally: provider.close()
            with self.assertRaises(ValueError):
                GdiDisplayProvider(SimpleNamespace(name='fixture',geometry=mode),backend=g,native_geometry=FrameGeometry(128,96))
        finally: g.source.close()

    def test_denies_unbound_and_mismatched_mode(self):
        mode=FrameGeometry(64,64); g=MemoryGdi(mode)
        with self.assertRaises(PermissionError): GdiDisplayProvider(SimpleNamespace(geometry=mode))
        row=DisplayPath((1,2,3),(2,4,6),INDIRECT_VIRTUAL,True)
        try:
            with self.assertRaises(PermissionError):
                BoundDisplaySource(row.target,mode,lambda binding:GdiDisplayProvider(binding,backend=g),paths=lambda:[row])
            self.assertEqual(g.open_names,[])
            with self.assertRaises(OSError):
                GdiDisplayProvider(SimpleNamespace(name='fixture',geometry=FrameGeometry(66,64)),backend=g)
            self.assertEqual(g.blit_count,0);self.assertEqual(g.closed,1)
            with self.assertRaises(ValueError):Gdi().open_source('DISPLAY')
            with self.assertRaises(ValueError):Gdi().open_source('')
        finally:
            g.source.close()
