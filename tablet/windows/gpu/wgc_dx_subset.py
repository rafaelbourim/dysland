import ctypes as c
from ctypes import wintypes as w
import wgc_mf_nvidia as nv
P,U=nv.P,nv.U
TEXTURE_IID="6f15aaf2-d208-4e89-9ab4-489535d34f9c"
class Adapter(c.Structure):
    _fields_=[("description",w.WCHAR*128),("vendor",U),("dev",U),("subsys",U),("rev",U),
              ("vram",c.c_size_t),("sram",c.c_size_t),("shared",c.c_size_t),("luid",c.c_longlong),("flags",U)]
class Texture(c.Structure):
    _fields_=[(n,U) for n in ("width","height","levels","array","fmt","samples","quality","usage","bind","cpu","misc")]
def method(o,n,r,*types):
    return c.WINFUNCTYPE(r,P,*types)(c.cast(o,c.POINTER(c.POINTER(P))).contents[n])
def create_texture(dev,desc):
    t=P()
    nv.check(nv.call(dev,5,(P,P,c.POINTER(P)),c.byref(desc),None,c.byref(t)),"CreateTexture2D")
    if not t:raise OSError("Texture unavailable")
    return t
release=nv.release
