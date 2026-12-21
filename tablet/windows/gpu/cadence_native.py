"""WinRT live route, usable only via explicit USB trial injection."""
import ctypes as c
import sys,time
from contextlib import ExitStack,contextmanager
from dataclasses import dataclass,replace
from pathlib import Path
from threading import get_ident
from ctypes import wintypes as w

from winrt_live_handles import setup_only,ExactMetadata,Size,close,obj
from wgc_gpu_bridge import nv,nvidia_device,bench_factory,P,U
from gpu_borrow import Borrow,resource_device
from wgc_vp_helpers import native,owned,query,fmt_bit,texture,Content,Stream
from frame_unavailable import NoFreshFrame
from epoch_seam import Surface,Rejected

@dataclass(frozen=True)
class MonitorMeta:
    handle:int
    width:int
    height:int
    name:str
    rect:tuple

class MI(c.Structure):
    _fields_=[("cb",w.DWORD),("rect",w.RECT),("work",w.RECT),("flags",w.DWORD),("name",w.WCHAR*32)]

def resolve_exact(b,check):
    if not b.allow_amyuni or b.mode is None:raise Rejected("signed Amyuni only")
    width,height,_,x,y,_,_=b.mode
    from gpu_orientation_contract import select_gpu_profile
    _,output=select_gpu_profile(int(height>width),b.mode)
    if output!=(b.geometry.width,b.geometry.height):raise Rejected("output geometry mismatch")
    u=c.WinDLL("user32")
    point=u.MonitorFromPoint;point.argtypes=(w.POINT,w.DWORD);point.restype=P
    get=u.GetMonitorInfoW;get.argtypes=(P,c.POINTER(MI));get.restype=w.BOOL
    rect=(x,y,x+width,y+height)
    def match():
        check()
        h=point(w.POINT(x+width//2,y+height//2),0)
        row=MI();row.cb=c.sizeof(MI)
        if (not h or not get(h,c.byref(row)) or row.flags&1 or
            row.name.casefold()!=b.name.casefold() or
            (row.rect.left,row.rect.top,row.rect.right,row.rect.bottom)!=rect or
            any(point(w.POINT(xx,yy),0)!=h for xx,yy in
                ((x,y),(x+width-1,y),(x,y+height-1),(x+width-1,y+height-1)))):
            raise Rejected("no exact nonprimary HMONITOR")
        return h
    handle=match()
    def fresh():return match()==handle
    return ExactMetadata(handle,width,height,fresh)


def require_cursor_and_border(session):
    # WinRT ABI boolean occupies one byte. Explicitly enable cursor; do not
    # mutate IsBorderRequired (read it and fail closed if not true).
    from winrt_live_handles import qi
    prop=c.c_ubyte()
    with nv.ptr(qi(session,"2c39ae40-7d2e-5044-804e-8b6799d4cf9e")) as cursor:
        nv.check(nv.call(cursor,7,(c.c_ubyte,),1),"set IsCursorCaptureEnabled")
        nv.check(nv.call(cursor,6,(P,),c.byref(prop)),"get IsCursorCaptureEnabled")
        if prop.value!=1:raise Rejected("WGC system cursor could not be enabled")
    prop.value=0
    with nv.ptr(qi(session,"f2cdd966-22ae-5ea1-9596-3a289344c3be")) as border:
        nv.check(nv.call(border,6,(P,),c.byref(prop)),"get IsBorderRequired")
        if prop.value!=1:raise Rejected("WGC indicator is not required; trial refused")


class AbiSession:
    def __init__(self,session,pool):
        self.session,self.pool=session,pool
    def start(self):
        # Session retains the Windows indicator. No border/access API.
        nv.check(nv.call(self.session,6,()),"GraphicsCaptureSession.StartCapture")
    def next(self):
        frame=P()
        nv.check(nv.call(self.pool,7,(c.POINTER(P),),c.byref(frame)),"TryGetNextFrame")
        return frame if frame else None
    def release(self,frame):
        try:close(frame)
        finally:nv.release(frame)

class CapturePump:
    """Single owner; bounded polling; no timer backlog or queued frames."""
    def __init__(self,abi,check,*,enabled=False,clock=time.monotonic,sleep=time.sleep):
        self.abi,self.check=abi,check
        self.clock,self.sleep=clock,sleep
        self.owner=get_ident()
        self.enabled=enabled is True
        self.started=False
        self.ended=False
        self.last=None
        self.timings={}
        self.last_dequeue=None
    def cancel(self):self.ended=True
    def guard(self):
        if get_ident()!=self.owner or not self.enabled or self.ended:raise Rejected("inactive capture epoch")
        self.check()
    def take(self,borrow):
        self.timings={}
        self.guard()
        def dequeue():
            began=time.perf_counter()
            try:return self.abi.next()
            finally:
                self.timings["wgc_gpu_poll_abi_sum_ms"]=self.timings.get("wgc_gpu_poll_abi_sum_ms",0.0)+time.perf_counter()-began
                self.timings["wgc_gpu_polls"]=self.timings.get("wgc_gpu_polls",0.0)+.001
        try:
            if not self.started:
                self.abi.start()
                self.started=True
                self.guard()
            end=self.clock()+.009
            frame=dequeue()
            while frame is None and self.clock()<end:
                self.sleep(min(.003,max(0,end-self.clock())))
                self.guard()
                frame=dequeue()
            if frame is None:raise NoFreshFrame()
            arrived=time.perf_counter()
            try:
                self.guard()
                t=time.perf_counter()
                owned,stamp=borrow(frame)
                self.timings["wgc_gpu_borrow_after_dequeue_ms"]=time.perf_counter()-t
                if type(stamp)is not int or (self.last is not None and stamp<=self.last):
                    raise Rejected("non-monotonic WGC capture timestamp")
                self.guard()
                if self.last is not None:
                    self.timings["wgc_gpu_source_stamp_gap_ms"]=(stamp-self.last)/10_000_000
                    self.timings["wgc_gpu_dequeue_gap_ms"]=arrived-self.last_dequeue
                self.last=stamp
                self.last_dequeue=arrived
                return owned,stamp
            finally:self.abi.release(frame)
        except NoFreshFrame:raise
        except BaseException:
            self.cancel();raise

def vp_converter(scope,device,ctx,bgra,width,height,out_w,out_h):
    vd=query(scope,device,"10ec4d5b-975a-4689-b9e4-d0aac30fe333","ID3D11VideoDevice")
    vc=query(scope,ctx,"61f21c45-3c0e-4a74-9cea-67100d9ad5e4","ID3D11VideoContext")
    cd=Content(0,30,1,width,height,30,1,out_w,out_h,0)
    en=owned(scope,vd,10,(P,),(c.byref(cd),),"CreateVideoProcessorEnumerator")
    fmt_bit(en,87,1);fmt_bit(en,103,2)
    vp=owned(scope,vd,4,(P,U),(en,0),"CreateVideoProcessor")
    native(vc,37,(P,U,U),vp,0,0)
    in_cs=U(0);out_cs=U(0x14)
    native(vc,28,(P,U,P),vp,0,c.byref(in_cs))
    native(vc,15,(P,P),vp,c.byref(out_cs))
    inp=owned(scope,vd,8,(P,P,P),(bgra,en,c.byref((U*4)(0,1,0,0))),"CreateVideoProcessorInputView")
    if (width,height)!=(out_w,out_h):
        src_rect=w.RECT(0,0,width,height);dest_rect=w.RECT(0,0,out_w,out_h)
        native(vc,30,(P,U,U,P),vp,0,1,c.byref(src_rect))
        native(vc,31,(P,U,U,P),vp,0,1,c.byref(dest_rect))
    ring=[]
    for _ in range(3):
        tex=texture(scope,device,out_w,out_h,103,0x20)
        dst=owned(scope,vd,9,(P,P,P),(tex,en,c.byref((U*4)(1,0,0,0))),"CreateVideoProcessorOutputView")
        ring.append((tex,dst))
    def convert(i):
        tex,dst=ring[i%3]
        st=Stream(1,0,0,0,0,None,inp,None,None,None,None)
        nv.check(nv.call(vc,53,(P,P,U,U,P),vp,dst,i,1,c.byref(st)),"VideoProcessorBlt")
        return tex
    return convert

def strict_exact(meta):
    # still_exact performs fresh binding/lease proof internally, then resolves HMONITOR.
    if not meta.still_exact():raise Rejected("HMONITOR binding changed")

@contextmanager
def _backend(binding,check):
    # Called solely by the explicitly-injected, authenticated stream.
    meta=resolve_exact(binding,check)
    width,height=meta.width,meta.height
    out_w,out_h=binding.geometry.width,binding.geometry.height
    def strict():
        strict_exact(meta)
    def allow():
        strict();return True
    with ExitStack() as scope:
        device=scope.enter_context(nvidia_device())
        ctx=P()
        native(device,40,(c.POINTER(P),),c.byref(ctx))
        if not ctx:raise Rejected("NVIDIA immediate context missing")
        scope.callback(nv.release,ctx)
        info,pool,session=scope.enter_context(setup_only(scope,metadata=meta,device=device,authorize=allow,private_handles=True))
        require_cursor_and_border(session)
        capture=CapturePump(AbiSession(session,pool),strict,enabled=True)
        borrow=Borrow(scope,device,ctx,width,height,strict)
        convert=vp_converter(scope,device,ctx,borrow.owned,width,height,out_w,out_h)
        with ExitStack() as enc:
            push,_=enc.enter_context(bench_factory()(out_w,out_h,30,12000000,device))
            class Native:
                def __init__(self):
                    self.seq=0
                    self.device=object()
                    self._expected=info.device_identity
                def acquire_owned(self,epoch):
                    def consume(frame):
                        sz=Size()
                        nv.check(nv.call(frame,8,(P,),c.byref(sz)),"frame ContentSize")
                        if (sz.width,sz.height)!=(width,height):raise Rejected("WGC mode changed")
                        stamp=c.c_longlong()
                        nv.check(nv.call(frame,7,(P,),c.byref(stamp)),"frame timestamp")
                        surface=obj(frame,6,(),(),"frame Surface")
                        results=[]
                        with nv.ptr(surface):
                            borrow.visit_winrt_surface(surface,int(stamp.value),lambda p,t:results.append((p,t)))
                        return results[0]
                    tex,stamp=capture.take(consume)
                    return Surface(epoch,self.device,width,height,"BGRA8",stamp,tex)
                def sample_stamp(self):
                    # The graphics API supplies an opaque frame. Do not request
                    # Surface, borrow or copy texture, convert, encode, or save it.
                    def metadata(frame):
                        size,stamp=Size(),c.c_longlong()
                        nv.check(nv.call(frame,8,(P,),c.byref(size)),"probe ContentSize")
                        if (size.width,size.height)!=(width,height):raise Rejected("WGC mode changed")
                        nv.check(nv.call(frame,7,(P,),c.byref(stamp)),"probe timestamp")
                        return None,int(stamp.value)
                    return capture.take(metadata)[1]
                @property
                def last_capture_metrics(self):return capture.timings
                def convert(self,frame):
                    strict()
                    if frame.value is not borrow.owned:raise Rejected("not owned BGRA slot")
                    tex=convert(self.seq)
                    if resource_device(tex)!=self._expected:raise Rejected("NV12 moved to another GPU")
                    strict()
                    return replace(frame,width=out_w,height=out_h,format="NV12",value=tex)
                def encode(self,frame,force):
                    strict()
                    result=push(frame.value,force)
                    self.seq+=1
                    if len(result)!=1:raise Rejected("missing AVC access unit")
                    return result[0]
                def abort_encoder(self):
                    capture.cancel()
                    enc.close()
            yield Native()

def opt_in_trial(*, explicit_reviewed_trial=False):
    """Nothing in the installed entry point calls this. No CLI/env implicit opt-in."""
    if explicit_reviewed_trial is not True:raise Rejected("WGC trial is off by default")
    return _backend
