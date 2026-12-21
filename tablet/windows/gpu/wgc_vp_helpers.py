import ctypes as c
from wgc_gpu_bridge import nv,dx,nvidia_device,bench_factory,P,U,R
PP=c.POINTER(P)
class Content(c.Structure):
    _fields_=[(n,U) for n in ("format","in_num","in_den","in_w","in_h","out_num","out_den","out_w","out_h","usage")]
class Stream(c.Structure):
    _fields_=[(n,U) for n in ("enable","index","input","past","future")]+[(n,P) for n in ("past_views","input_view","future_views","past_right","input_right","future_right")]

def owned(scope,iface,slot,types,args,label):
    p=P()
    nv.check(nv.call(iface,slot,types+(PP,),*args,c.byref(p)),label)
    if not p:raise RuntimeError(label+" returned no object")
    scope.callback(nv.release,p)
    return p
def query(scope,obj,iid,label):
    return owned(scope,obj,0,(P,),(c.byref(nv.guid(iid)),),label)
def texture(scope,dev,w,h,fmt,bind):
    result=dx.create_texture(dev,dx.Texture(w,h,1,1,fmt,1,0,0,bind,0,0))
    scope.callback(nv.release,result)
    return result
def native(obj,slot,typ,*args):
    return dx.method(obj,slot,None,*typ)(obj,*args)
def fmt_bit(enum,fmt,flag):
    features=U()
    nv.check(nv.call(enum,8,(U,c.POINTER(U)),fmt,c.byref(features)),"CheckVideoProcessorFormat")
    if not features.value&flag:raise RuntimeError(f"format={fmt} flags={features.value} need={flag}")
