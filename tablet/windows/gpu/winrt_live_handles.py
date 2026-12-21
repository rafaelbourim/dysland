"""WinRT ABI setup only: no StartCapture, no acquisition, no window or network."""
import ctypes as c
from ctypes import wintypes as w
from contextlib import contextmanager
from threading import get_ident
from dataclasses import dataclass

P=c.c_void_p; PP=c.POINTER(P); R=c.c_long; U=c.c_uint
from wgc_gpu_bridge import nv
class Size(c.Structure):
    _fields_=[("width",c.c_int),("height",c.c_int)]

IID_CLOSE="30d5a829-7fa4-4026-83bb-d75bae4ea99e"
IID_ITEM="79c3f95b-31f7-4ec2-a464-632ef5d30760"
IID_INTEROP="3628e81b-3cac-4c60-b7f4-23ce0e0c3356"
IID_POOL_STATICS2="589b103f-6bbc-5df5-a991-02e28b3b66d5"
IID_DXGI_DEV="54ec77fa-1377-44e6-8c32-88fd5f44c84c"

class Unsupported(RuntimeError):pass

def obj(iface,slot,types,args,label):
    p=P()
    nv.check(nv.call(iface,slot,types+(PP,),*args,c.byref(p)),label)
    if not p:raise Unsupported(label+" empty")
    return p

def qi(o,g):
    return obj(o,0,(P,),(c.byref(nv.guid(g)),),"QueryInterface "+g)

def close(o):
    closable=qi(o,IID_CLOSE)
    with nv.ptr(closable):nv.check(nv.call(closable,6,()),"IClosable.Close")

class WinRt:
    def __init__(self,scope):
        self.dll=c.WinDLL("combase")
        d=self.dll
        d.RoInitialize.argtypes=(U,);d.RoInitialize.restype=R
        d.RoUninitialize.argtypes=();d.RoUninitialize.restype=None
        d.WindowsCreateString.argtypes=(w.LPCWSTR,U,PP);d.WindowsCreateString.restype=R
        d.WindowsDeleteString.argtypes=(P,);d.WindowsDeleteString.restype=R
        d.RoGetActivationFactory.argtypes=(P,P,PP);d.RoGetActivationFactory.restype=R
        h=int(d.RoInitialize(1))
        if h not in (0,1):nv.check(h,"RoInitialize(MTA)")
        scope.callback(d.RoUninitialize)
    def activation(self,name,g):
        s=P();p=P();d=self.dll
        nv.check(d.WindowsCreateString(name,len(name),c.byref(s)),"WindowsCreateString")
        try:nv.check(d.RoGetActivationFactory(s,c.byref(nv.guid(g)),c.byref(p)),"RoGetActivationFactory")
        finally:d.WindowsDeleteString(s)
        if not p:raise Unsupported("empty WinRT activation factory")
        return p

@dataclass(frozen=True)
class ExactMetadata:
    handle: int
    width: int
    height: int
    still_exact: object

@dataclass(frozen=True)
class Prepared:
    device_identity: int
    width: int
    height: int

def identity(obj):
    with nv.ptr(qi(obj,"00000000-0000-0000-c000-000000000046")) as p:return p.value

@contextmanager
def setup_only(scope, *, metadata, device, authorize, private_handles=False):
    """Requires a fresh proof closure from signed-exact resolver, not a display number.
    Factory and device are same-process. Does not expose the session or call StartCapture.
    """
    owner=get_ident()
    def demand():
        if get_ident()!=owner or authorize() is not True or metadata.still_exact() is not True:
            raise PermissionError("Amyuni topology or authorized epoch changed")
    if type(metadata)is not ExactMetadata or not metadata.handle or not device:
        raise PermissionError("exact resolver + existing device required")
    if not (64<=metadata.width<=4096 and 64<=metadata.height<=4096):
        raise PermissionError("invalid present geometry")
    demand()
    rt=WinRt(scope)
    d3d=c.WinDLL("d3d11").CreateDirect3D11DeviceFromDXGIDevice
    d3d.argtypes=(P,PP);d3d.restype=R
    with nv.ptr(qi(device,IID_DXGI_DEV)) as dg:
        wrapped=P()
        nv.check(d3d(dg,c.byref(wrapped)),"CreateDirect3D11DeviceFromDXGIDevice")
    if not wrapped:raise Unsupported("WinRT wrapping returned no object")
    scope.callback(nv.release,wrapped)
    # Prove the WinRT device wrapper resolves back to the exact supplied COM identity.
    with nv.ptr(qi(wrapped,"a9b3d012-3df2-4ee3-b8d1-8695f457d3c1")) as native:
        with nv.ptr(obj(native,3,(P,),(c.byref(nv.guid(IID_DXGI_DEV)),),"unwrap WinRT device")) as unwrapped:
            if identity(unwrapped)!=identity(device):raise PermissionError("WinRT selected different device")
    with nv.ptr(rt.activation("Windows.Graphics.Capture.GraphicsCaptureItem",IID_INTEROP)) as act:
        demand()
        item=obj(act,4,(P,P),(metadata.handle,c.byref(nv.guid(IID_ITEM))),"CreateForMonitor exact")
    scope.callback(nv.release,item)
    sz=Size()
    nv.check(nv.call(item,7,(P,),c.byref(sz)),"GraphicsCaptureItem.Size")
    if (sz.width,sz.height)!=(metadata.width,metadata.height):raise PermissionError("same-mode proof failed")
    with nv.ptr(rt.activation("Windows.Graphics.Capture.Direct3D11CaptureFramePool",IID_POOL_STATICS2)) as ps:
        demand()
        pool=obj(ps,6,(P,c.c_int,c.c_int,Size),(wrapped,87,2,sz),"CreateFreeThreaded")
    scope.callback(nv.release,pool);scope.callback(close,pool)
    demand()
    session=obj(pool,10,(P,),(item,),"CreateCaptureSession unstarted")
    scope.callback(nv.release,session);scope.callback(close,session)
    demand()
    out=Prepared(identity(device),sz.width,sz.height)
    yield (out,pool,session) if private_handles is True else out
    if private_handles is not True:demand()
