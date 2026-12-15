"""Capture-to-wire composition for an isolated, explicitly authorized session.
No network, execution on import, UI, capture fallback, or enrollment by name.
"""
from dataclasses import dataclass
from amyuni_provenance import select_amyuni
from display_inventory import current_paths
from display_provider import FrameGeometry
from fast_nv12 import LocalNv12
from gdi_display_source import GdiDisplayProvider
from mf_h264_encoder import encode_nv12,open_encoder
from synthetic_host import MAX_FRAME, VIDEO, record
from windows_monitor_module import BoundDisplaySource

def fit_capture(mode):
    """Preserve source aspect exactly with bounded, even NV12 dimensions."""
    from math import gcd
    width,height=mode[:2]
    if not (64<=width<=3840 and 64<=height<=2160):
        raise ValueError("Mode outside capture limits")
    factor=gcd(width,height)
    a,b=width//factor,height//factor
    max_w,max_h=(1280,720) if width>=height else (720,1280)
    k=min(factor,max_w//a,max_h//b)
    k-=k%2
    if min(k*a,k*b)<64:
        raise ValueError("Cannot fit approved mode to even bounded resolution")
    return FrameGeometry(k*a,k*b)

@dataclass(frozen=True)
class CaptureOffer:
    target:tuple
    mode:tuple
    geometry:FrameGeometry

def discovery():
    row=select_amyuni(current_paths())
    if not row:return None
    return CaptureOffer(row.target,row.mode,fit_capture(row.mode))

def open_capture(offer, *, confirmation=False, duration=60):
    """Fresh proof at open, revalidated by BoundDisplaySource/GDI throughout."""
    if confirmation is not True or not isinstance(offer,CaptureOffer):
        raise PermissionError("Explicit capture confirmation and exact offer required")
    if discovery()!=offer:
        raise PermissionError("Display identity or mode changed before opening")
    native=FrameGeometry(*offer.mode[:2])
    def factory(binding):
        if binding.mode!=offer.mode:
            raise PermissionError("Mode changed during acquisition")
        return GdiDisplayProvider(binding,native_geometry=native,converter_factory=LocalNv12)
    return BoundDisplaySource(offer.target,offer.geometry,factory,user_confirmed=True,allow_amyuni=True,duration=duration)

class LocalBurstSession:
    """Short isolated 1823 transaction; no listener or arbitrary send callback."""
    def __init__(self,source):
        self.source=source
        self.seq=0

    def video_records(self,count,*,force_key=False):
        if type(count) is not int or not 1<=count<=4:raise ValueError("diagnostic batch size outside limits")
        g=self.source.geometry
        raw=[self.source.frame_nv12(self.seq+n) for n in range(count)]
        if not self.source.still_valid():raise PermissionError("Lease expired before encoding")
        encoded=encode_nv12(raw,g.width,g.height,force_frames=(0,) if force_key else ())
        if not self.source.still_valid():raise PermissionError("Lease expired during encoding")
        if len(encoded)!=count:raise OSError("Unexpected encoder frame count")
        self.seq+=count
        result=[]
        for frame in encoded:
            if not frame or len(frame)>=MAX_FRAME:raise OSError("Invalid frame")
            import re
            types={n[0]&31 for n in re.split(rb"\x00\x00(?:\x00)?\x01",frame)[1:] if n}
            result.append(record(VIDEO,bytes((int(5 in types),))+frame))
        return result


USB_FPS=25

class UsbLiveSession:
    """One frame at a time, one encoder per geometry, no queue."""
    def __init__(self,source,scope):
        self.source=source
        g=source.geometry
        self.push,_=scope.enter_context(open_encoder(g.width,g.height,USB_FPS,2400000,realtime=True))
        self.seq=0
        self.config={}

    def video_record(self,force_key=False,metrics=None):
        import re
        from time import perf_counter as stamp
        began=stamp()
        raw=self.source.frame_nv12(self.seq)
        if not self.source.still_valid():raise PermissionError("Lease expired before encoding")
        captured=stamp()
        if metrics is not None:metrics("capture_ms",captured-began)
        key=force_key or self.seq%USB_FPS==0
        encoded=self.push(raw,key)
        if metrics is not None:metrics("encode_ms",stamp()-captured)
        if len(encoded)!=1:raise OSError("H264 encoder did not emit one frame immediately")
        frame=encoded[0]
        types={}
        for nal in re.split(rb"\x00\x00(?:\x00)?\x01",frame)[1:]:
            if nal:types[nal[0]&31]=nal
        for n in (7,8):
            if n in types:self.config[n]=types[n]
        if 5 in types:
            if set(self.config)!={7,8}:raise OSError("IDR missing decoder configuration")
            if not {7,8}<=types.keys():
                frame=b''.join(b"\x00\x00\x00\x01"+self.config[n] for n in (7,8) if n not in types)+frame
        elif key:
            raise OSError("H264 encoder did not honor IDR request")
        if not frame or len(frame)>=MAX_FRAME:raise OSError("Invalid frame")
        self.seq+=1
        return record(VIDEO,bytes((int(5 in types),))+frame)
