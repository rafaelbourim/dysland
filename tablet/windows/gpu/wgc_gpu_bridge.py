import ctypes as c
from pathlib import Path
from contextlib import contextmanager
import wgc_mf_nvidia as nv
import wgc_dx_subset as dx
from wgc_dx_subset import Adapter
BASE=Path(__file__).resolve().parent
P,U,R=nv.P,nv.U,nv.R

@contextmanager
def nvidia_device():
    make=c.WinDLL("dxgi").CreateDXGIFactory1
    make.argtypes=(P,c.POINTER(P));make.restype=R
    fac=P()
    nv.check(make(c.byref(nv.guid("770aae78-f26f-4dba-a829-253c83d1b387")),c.byref(fac)),"DXGI factory")
    with nv.ptr(fac):
        for i in range(8):
            a=P()
            hr=nv.call(fac,12,(U,c.POINTER(P)),i,c.byref(a))
            if hr&0xffffffff==0x887a0002:break
            nv.check(hr,"DXGI adapter")
            with nv.ptr(a):
                desc=Adapter()
                nv.check(nv.call(a,10,(c.POINTER(Adapter),),c.byref(desc)),"DXGI adapter desc")
                if desc.vendor!=0x10de or desc.flags&2:continue
                create=c.WinDLL("d3d11").D3D11CreateDevice
                create.argtypes=(P,U,P,U,P,U,U,c.POINTER(P),P,c.POINTER(P));create.restype=R
                dev=P();ctx=P()
                nv.check(create(a,0,None,0x820,None,0,7,c.byref(dev),None,c.byref(ctx)),"D3D11 NVIDIA device")
                with nv.ptr(dev),nv.ptr(ctx):yield dev
                return
    raise RuntimeError("NVIDIA D3D11 adapter unavailable")

def attach_manager(dll,transform,dev,scope):
    f=dll.MFCreateDXGIDeviceManager
    f.argtypes=(c.POINTER(U),c.POINTER(P));f.restype=R
    token=U();manager=P()
    nv.check(f(c.byref(token),c.byref(manager)),"MFCreateDXGIDeviceManager")
    scope.callback(nv.release,manager)
    nv.check(nv.call(manager,7,(P,U),dev,token),"DXGI ResetDevice")
    nv.check(nv.call(transform,23,(U,c.c_size_t),2,manager.value),"MFT set D3D manager")

@contextmanager
def surface_sample(dll,tex,index,fps):
    make=dll.MFCreateDXGISurfaceBuffer
    make.argtypes=(P,P,U,R,c.POINTER(P));make.restype=R
    buf=P()
    nv.check(make(c.byref(nv.guid(dx.TEXTURE_IID)),tex,0,0,c.byref(buf)),"MFCreateDXGISurfaceBuffer")
    with nv.ptr(buf),nv.make(dll,"MFCreateSample") as s:
        nv.check(nv.call(s,42,(P,),buf),"AddBuffer")
        nv.check(nv.call(s,36,(c.c_longlong,),index*10_000_000//fps),"SetSampleTime")
        nv.check(nv.call(s,38,(c.c_longlong,),10_000_000//fps),"SetSampleDuration")
        yield s

def bench_factory():
    # Reuse current NVENC event and H.264 settings for a controlled A/B.
    src=(BASE/"wgc_mf_nvidia.py").read_text(encoding="utf-8-sig")
    pairs=[
      ("def open_nvenc_native(w,h,fps,bps):","def open_nvenc_native(w,h,fps,bps,dev):"),
      ("        for key,v,vt in","        attach_manager(dll,trans,dev,scope)\n        for key,v,vt in"),
      ("if type(raw) is not bytes or len(raw)!=count or type(key) is not bool:","if not isinstance(raw,P) or not raw or type(key) is not bool:"),
      ("with sample(dll,count,raw,index=index,fps=fps) as data:","with surface_sample(dll,raw,index,fps) as data:"),
    ]
    for a,b in pairs:
        if src.count(a)!=1:raise RuntimeError("Local encoder implementation has changed")
        src=src.replace(a,b)
    env={"attach_manager":attach_manager,"surface_sample":surface_sample}
    exec(compile(src,"<isolated NVENC surface adapter>","exec"),env)
    return env["open_nvenc_native"]
