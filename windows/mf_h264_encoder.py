"""Bounded inbox Windows Media Foundation encoder. No desktop or display APIs."""
import ctypes as c
from ctypes import wintypes as w
from contextlib import contextmanager,ExitStack
from uuid import UUID

P=c.c_void_p
U=w.DWORD
Q=c.c_ulonglong
I64=c.c_longlong
R=c.c_long
MFT_NEED_MORE=0xC00D6D72
BEGIN_STREAM=0x10000000
START_STREAM=0x10000003
END_STREAM=0x10000002
DRAIN=1
GUID=(c.c_ubyte*16)
VIDEO='73646976-0000-0010-8000-00aa00389b71'
NV12='3231564e-0000-0010-8000-00aa00389b71'
H264='34363248-0000-0010-8000-00aa00389b71'
MAJOR='48eba18e-f8c9-4687-bf11-0a74c9f96a8f'
SUBTYPE='f7e34c9a-42e8-4714-b74b-cb29d72c35e5'
FRAME_SIZE='1652c33d-d6b2-4012-b834-72030849a37d'
FRAME_RATE='c459a2e8-3d2c-4e44-b132-fee5156c7bb0'
ASPECT='c6376a1e-8d0a-4027-be45-6d9a0ad39bb6'
INTERLACE='e2724bb8-e676-4806-b4b2-a8d6efb44ccd'
BITRATE='20332624-fb0d-4d9e-bd0d-cbf6786c102e'
PROFILE='ad76a80b-2d5c-4e0b-b375-64e520137036'
IID_MFT='bf94c121-5b05-4e6f-8000-ba598961414d'
CLSID_AVC='6ca50344-051a-4ded-9779-a43305165e35'
IC_ADAPTER='901db4c7-31ce-41a2-85dc-8fa0bf41b8da'
KEYFRAME='398c1b98-8353-475a-9ef2-8f265d260345'

class VariantData(c.Union):
    _fields_=[('u32',U),('size_binding',P*2)]

class Variant(c.Structure):
    _fields_=[('vt',w.WORD),('pad1',w.WORD),('pad2',w.WORD),('pad3',w.WORD),('value',VariantData)]

def codec_setting(transform,name,value_int,vt=19):
    interface = guid(IC_ADAPTER)
    codec=P()
    check(call(transform,0,(c.POINTER(GUID),c.POINTER(P)),c.byref(interface),c.byref(codec)), 'ICodecAPI')
    with ptr(codec):
        value=Variant()
        value.vt=vt
        value.value.u32=value_int
        idr=guid(name)
        check(call(codec,9,(c.POINTER(GUID),c.POINTER(Variant)),c.byref(idr),c.byref(value)), 'CodecAPI SetValue')

def force_idr(transform):
    codec_setting(transform,KEYFRAME,1)

class BufferInfo(c.Structure):
    _fields_=[('flags',U),('size',U),('alignment',U)]
class Output(c.Structure):
    _fields_=[('stream',U),('sample',P),('status',U),('events',P)]
def guid(x):return GUID.from_buffer_copy(UUID(x).bytes_le)

def check(code,what):
    if code<0:raise OSError(f'{what}: HRESULT 0x{code & 0xffffffff:08X}')

def call(p,idx,types,*args,result=R):
    table=c.cast(p,c.POINTER(c.POINTER(P))).contents
    return c.WINFUNCTYPE(result,P,*types)(table[idx])(p,*args)

def release(p):
    if p:call(p,2,(),result=U)

@contextmanager
def ptr(value):
    if not value:raise OSError('Unexpected empty COM object')
    try:yield value
    finally:release(value)

@contextmanager
def mf():
    ole=c.WinDLL('ole32')
    ole.CoInitializeEx.argtypes=(P,U)
    ready=ole.CoInitializeEx(None,2)
    changed=ready==-2147417850
    if not changed:check(ready,'CoInitializeEx')
    dll=c.WinDLL('mfplat')
    dll.MFStartup.argtypes=(U,U)
    try:
        check(dll.MFStartup(0x00020070,1),'MFStartup')
        try:yield dll,ole
        finally:dll.MFShutdown()
    finally:
        if not changed:ole.CoUninitialize()

def make(dll,name,*args):
    signatures={'MFCreateMediaType':(), 'MFCreateSample':(), 'MFCreateMemoryBuffer':(U,)}
    f=getattr(dll,name);f.argtypes=(*signatures[name],c.POINTER(P));f.restype=R
    p=P()
    check(f(*args,c.byref(p)),name)
    return ptr(p)

def attribute(media,index,name,val,kind):
    key=guid(name)
    check(call(media,index,(c.POINTER(GUID),kind),c.byref(key),val),name)

@contextmanager
def media_type(dll,width,height,fps,subtype,bitrate=600000):
    with make(dll,'MFCreateMediaType') as media:
        for name,val in [(MAJOR,VIDEO),(SUBTYPE,subtype)]:
            attribute(media,24,name,c.byref(guid(val)),c.POINTER(GUID))
        for name,top,bottom in [(FRAME_SIZE,width,height),(FRAME_RATE,fps,1),(ASPECT,1,1)]:
            attribute(media,22,name,(top<<32)|bottom,Q)
        attribute(media,21,INTERLACE,2,U)
        if subtype==H264:
            attribute(media,21,PROFILE,66,U)
            attribute(media,21,BITRATE,bitrate,U)
        yield media

def get_transform(ole):
    clsid,iid=guid(CLSID_AVC),guid(IID_MFT)
    ole.CoCreateInstance.argtypes=(P,P,U,P,c.POINTER(P))
    out=P()
    check(ole.CoCreateInstance(c.byref(clsid),None,1,c.byref(iid),c.byref(out)),'H264 MFT activation')
    return ptr(out)

@contextmanager
def memory_lock(buffer):
    position=P();maximum=U();length=U()
    check(call(buffer,3,(c.POINTER(P),c.POINTER(U),c.POINTER(U)),c.byref(position),c.byref(maximum),c.byref(length)),'Buffer Lock')
    try:yield position,maximum.value,length.value
    finally:check(call(buffer,4,()),'Buffer Unlock')

@contextmanager
def sample(dll,capacity,data=None,index=0,fps=30):
    with make(dll,'MFCreateSample') as s,make(dll,'MFCreateMemoryBuffer',capacity) as b:
        check(call(s,42,(P,),b),'Sample.AddBuffer')
        if data is not None:
            with memory_lock(b) as (address,limit,_):
                if len(data)>limit:raise ValueError('sample exceeds buffer')
                c.memmove(address,data,len(data))
            check(call(b,6,(U,),len(data)),'Buffer.SetCurrentLength')
            tick=10_000_000//fps
            check(call(s,36,(I64,),index*tick),'Sample.SetSampleTime')
            check(call(s,38,(I64,),tick),'Sample.SetSampleDuration')
        yield s

def read_sample(s):
    buffer=P()
    check(call(s,41,(c.POINTER(P),),c.byref(buffer)),'Sample.ConvertToContiguousBuffer')
    with ptr(buffer),memory_lock(buffer) as (address,_,length):
        if not 0<length<4*1024*1024:raise ValueError('encoded sample out of range')
        return c.string_at(address,length)

def encode_nv12(frames,width,height,fps=30, *, force_frames=()):
    """Receives only bounded owned in-memory frames; no source is acquired here."""
    size=width*height*3//2
    if not (64<=min(width,height)<=720 and max(width,height)<=1280 and width%2==height%2==0 and 1<=len(frames)<=30
            and 1<=fps<=30 and all(type(data) is bytes and len(data)==size for data in frames)):
        raise ValueError('invalid bounded NV12 fixture')
    with open_encoder(width,height,fps) as (push,drain):
        out=[packet for index,data in enumerate(frames) for packet in push(data,index in force_frames)]
        out.extend(drain())
    if len(out)!=len(frames):raise OSError('Unexpected output frame count')
    return out

@contextmanager
def open_encoder(width,height,fps,bitrate=600000, *, realtime=False):
    """One transform on the calling thread, bound to one geometry."""
    if not (64<=min(width,height)<=720 and max(width,height)<=1280 and width%2==height%2==0
            and 1<=fps<=30 and 600000<=bitrate<=4000000):
        raise ValueError('invalid encoder configuration')
    size=width*height*3//2
    with mf() as (dll,ole),get_transform(ole) as m:
        if realtime:
            codec_setting(m,"9c27891a-ed7a-40e1-88e8-b22727a024ee",65535,11)
        with media_type(dll,width,height,fps,H264,bitrate) as target,media_type(dll,width,height,fps,NV12) as source:
            check(call(m,16,(U,P,U),0,target,0),'SetOutputType(H264)')
            check(call(m,15,(U,P,U),0,source,0),'SetInputType(NV12)')
        desc=BufferInfo()
        check(call(m,7,(U,c.POINTER(BufferInfo)),0,c.byref(desc)),'GetOutputStreamInfo')
        def message(code):check(call(m,23,(U,c.c_size_t),code,0),'ProcessMessage')
        def pull():
            out=[]
            for _ in range(45):
                with ExitStack() as close:
                    s=None if desc.flags&0x100 else close.enter_context(sample(dll,max(desc.size,width*height*2)))
                    result=Output(0,s,None or 0,None)
                    status=U()
                    hr=call(m,25,(U,U,c.POINTER(Output),c.POINTER(U)),0,1,c.byref(result),c.byref(status))
                    if result.events:release(result.events)
                    rv=result.sample
                    if rv and (s is None or rv!=s.value):close.callback(release,rv)
                    if (hr&0xffffffff)==MFT_NEED_MORE:return out
                    check(hr,'ProcessOutput')
                    if rv:out.append(read_sample(rv))
            raise RuntimeError('Unbounded encoder output')
        message(BEGIN_STREAM);message(START_STREAM)
        sequence=0
        def push(data,key=False):
            nonlocal sequence
            if type(data) is not bytes or len(data)!=size:raise ValueError('Invalid NV12 frame')
            if key:force_idr(m)
            with sample(dll,size,data,sequence,fps) as s:
                check(call(m,24,(U,P,U),0,s,0),'ProcessInput')
            sequence+=1
            return pull()
        def drain():
            message(END_STREAM);message(DRAIN)
            return pull()
        yield push,drain
