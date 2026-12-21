"""Same-process GPU resource identity and borrow seam. No acquisition is implemented."""
import ctypes as c
from threading import get_ident
from wgc_gpu_bridge import nv,dx
from winrt_live_handles import identity,obj,qi
P=nv.P; U=nv.U; PP=c.POINTER(P)
IID_SURFACE_INTERFACE="a9b3d012-3df2-4ee3-b8d1-8695f457d3c1"
IID_TEXTURE=dx.TEXTURE_IID

def resource_device(child):
    dev=P()
    dx.method(child,3,None,PP)(child,c.byref(dev))
    if not dev:raise PermissionError("no resource device")
    with nv.ptr(dev):return identity(dev)

class Borrow:
    def __init__(self,scope,device,context,w,h,check):
        if resource_device(context)!=identity(device):
            raise PermissionError("immediate context is from another device")
        self.device=identity(device);self.ctx=context
        self.w,self.h=w,h
        self.check=check
        self.owner=get_ident();self.ended=False;self.busy=False
        self.owned=dx.create_texture(device,dx.Texture(w,h,1,1,87,1,0,0,0x28,0,0))
        scope.callback(nv.release,self.owned)
    def demand(self):
        if get_ident()!=self.owner or self.ended:raise PermissionError("GPU borrow epoch ended")
        self.check()
    def _visit_texture(self,source,timestamp,consume):
        # Downstream callback may enqueue GPU commands on this immediate context;
        # it must not store the pointer or release it. Wire commit is outside.
        self.demand()
        if self.busy:raise PermissionError("reentrant borrow")
        self.busy=True
        try:
            d=dx.Texture()
            dx.method(source,10,None,c.POINTER(dx.Texture))(source,c.byref(d))
            if resource_device(source)!=self.device or (d.width,d.height,d.levels,d.array,d.fmt,d.samples,d.quality)!=(self.w,self.h,1,1,87,1,0):
                raise PermissionError("wrong COM device or BGRA geometry")
            self.demand()
            dx.method(self.ctx,47,None,P,P)(self.ctx,self.owned,source)
            self.demand()
            consume(self.owned,timestamp)
            self.demand()
        except BaseException:
            self.ended=True
            raise
        finally:self.busy=False
    def visit_winrt_surface(self,surface,timestamp,consume):
        # This method has no facility to acquire a frame, only unwrap an existing owned result.
        self.demand()
        with nv.ptr(qi(surface,IID_SURFACE_INTERFACE)) as access:
            with nv.ptr(obj(access,3,(P,),(c.byref(nv.guid(IID_TEXTURE)),),"WinRT underlying texture")) as texture:
                self._visit_texture(texture,timestamp,consume)
