from wgc_mf_core import *
import re,time,statistics
class MediaTypeInfo(c.Structure):
    _fields_=[("major",GUID),("subtype",GUID)]
CAT=guid("f79eac7d-e545-4387-bdee-d647d7bde42a")
IID_EVENTS=guid("2cd0bd52-bcd5-4b89-b62c-eadc0c031e7d")
ASYNC_UNLOCK="e5666d6b-3422-4eb6-a421-da7db1f8e207"
NAME="314ffbae-5b41-4c95-9c19-4e7d586face3"
def get_name(p):
    b=c.create_unicode_buffer(256);length=U()
    hr=call(p,12,(P,P,U,c.POINTER(U)),c.byref(guid(NAME)),b,len(b),c.byref(length))
    return b.value if hr==0 else 'unnamed'

@contextmanager
def select_nvidia(dll,ole):
    f=dll.MFTEnumEx
    f.argtypes=(GUID,U,c.POINTER(MediaTypeInfo),c.POINTER(MediaTypeInfo),c.POINTER(c.POINTER(P)),c.POINTER(U));f.restype=R
    items=c.POINTER(P)();n=U();info=MediaTypeInfo(guid(VIDEO),guid(H264))
    check(f(CAT,4,None,c.byref(info),c.byref(items),c.byref(n)),'MFTEnumEx')
    try:
        if n.value>128:raise OSError('Unexpected Hardware encoder inventory')
        exact=[items[i] for i in range(n.value) if get_name(items[i])=='NVIDIA H.264 Encoder MFT']
        if len(exact)!=1:raise OSError('Unique NVIDIA H.264 transform absent')
        yield exact[0]
    finally:
        if items:
            for i in range(n.value):release(items[i])
            ole.CoTaskMemFree.argtypes=(P,);ole.CoTaskMemFree(items)

@contextmanager
def open_nvenc_native(w,h,fps,bps):
    if (w,h) not in ((1200,1920),(1920,1200),(900,1440)) or fps not in (30,60) or not 600000<=bps<=12000000:
        raise ValueError('Unsupported bounded NVENC profile')
    count=w*h*3//2
    with mf() as (dll,ole),select_nvidia(dll,ole) as a,ExitStack() as scope:
        trans=P()
        check(call(a,33,(P,c.POINTER(P)),c.byref(guid(IID_MFT)),c.byref(trans)),'IMFActivate')
        scope.callback(release,trans)
        scope.callback(lambda:call(a,34,()))
        attrs=P()
        check(call(trans,8,(c.POINTER(P),),c.byref(attrs)),'attributes')
        with ptr(attrs):attribute(attrs,21,ASYNC_UNLOCK,1,U)
        for key,v,vt in [('9c27891a-ed7a-40e1-88e8-b22727a024ee',65535,11),('8d390aac-dc5c-4200-b57f-814d04babab2',0,19)]:
            try:codec_setting(trans,key,v,vt)
            except OSError:pass
        eventer=P()
        check(call(trans,0,(P,c.POINTER(P)),c.byref(IID_EVENTS),c.byref(eventer)),'IMFMediaEventGenerator')
        scope.callback(release,eventer)
        with media_type(dll,w,h,fps,H264,bps) as target,media_type(dll,w,h,fps,NV12) as source:
            check(call(trans,16,(U,P,U),0,target,0),'SetOutputType')
            check(call(trans,15,(U,P,U),0,source,0),'SetInputType')
        desc=BufferInfo();check(call(trans,7,(U,c.POINTER(BufferInfo)),0,c.byref(desc)),'GetOutputStreamInfo')
        for cmd in (BEGIN_STREAM,START_STREAM):check(call(trans,23,(U,c.c_size_t),cmd,0),'ProcessMessage')
        def event(dead):
            while time.perf_counter()<dead:
                ev=P();hr=call(eventer,3,(U,c.POINTER(P)),1,c.byref(ev))
                if hr&0xffffffff==0xC00D3E80:time.sleep(.001);continue
                check(hr,'GetEvent')
                with ptr(ev):
                    kind=U();check(call(ev,33,(c.POINTER(U),),c.byref(kind)),'GetEventType')
                    state=R();check(call(ev,35,(c.POINTER(R),),c.byref(state)),'GetStatus')
                    check(state.value,'AsyncEvent')
                    return kind.value
            raise TimeoutError('NVIDIA H264 timed out')
        credits=0
        index=0
        def push(raw,key=False):
            nonlocal credits,index
            if type(raw) is not bytes or len(raw)!=count or type(key) is not bool:
                raise ValueError('Wrong bounded NV12 input')
            dead=time.perf_counter()+(1.0 if index==0 else .20)
            for _ in range(16):
                if credits:break
                kind=event(dead)
                if kind==601:credits+=1
                elif kind==602:raise OSError('Unexpected previous NVIDIA H264 frame')
            if not credits:raise OSError('No NVIDIA input credit')
            if key:force_idr(trans)
            with sample(dll,count,raw,index=index,fps=fps) as data:
                check(call(trans,24,(U,P,U),0,data,0),'ProcessInput')
            credits-=1
            for _ in range(16):
                kind=event(dead)
                if kind==601:
                    credits+=1
                    continue
                if kind!=602:continue
                with ExitStack() as buffers:
                    s=None if desc.flags&0x300 else buffers.enter_context(sample(dll,max(desc.size,w*h*2)))
                    result=Output(0,s,0,None)
                    status=U();hr=call(trans,25,(U,U,c.POINTER(Output),c.POINTER(U)),0,1,c.byref(result),c.byref(status))
                    if result.events:buffers.callback(release,result.events)
                    if result.sample and (s is None or result.sample!=s.value):buffers.callback(release,result.sample)
                    check(hr,'ProcessOutput')
                    packet=read_sample(result.sample)
                    index+=1
                    return [packet]
            raise OSError('Too many NVIDIA events before output')
        yield push, (lambda: [])
