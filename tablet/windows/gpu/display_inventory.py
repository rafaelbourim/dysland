"""Windows query-only topology and fail-closed enrolled-target selector."""
from dataclasses import dataclass
import ctypes as c
from ctypes import wintypes as w

ONLY_ACTIVE=2
MORE_DATA=122
INDIRECT_PHYSICAL=16
INDIRECT_VIRTUAL=17

class Luid(c.Structure):
    _fields_=[('lo',w.DWORD),('hi',w.LONG)]
    def key(self):return self.hi,self.lo
class Source(c.Structure):
    _fields_=[('adapter',Luid),('index',w.UINT),('mode',w.UINT),('status',w.UINT)]
class Pair(c.Structure):
    _fields_=[('first',w.UINT),('second',w.UINT)]
class Target(c.Structure):
    _fields_=[('adapter',Luid),('index',w.UINT),('mode',w.UINT),('tech',c.c_int),('rotation',c.c_int),
              ('scaling',c.c_int),('refresh',Pair),('scan',c.c_int),('available',w.BOOL),('status',w.UINT)]
class DisplayPath(c.Structure):
    _fields_=[('source',Source),('target',Target),('flags',w.UINT)]
class SourceMode(c.Structure):
    _fields_=[('width',w.UINT),('height',w.UINT),('format',c.c_int),('x',w.LONG),('y',w.LONG)]
class ModeDetail(c.Union):
    _fields_=[('size_and_alignment',c.c_uint64*6),('source',SourceMode)]
class ModeInfo(c.Structure):
    _fields_=[('info',c.c_int),('index',w.UINT),('adapter',Luid),('detail',ModeDetail)]
@dataclass(frozen=True)
class Path:
    source:tuple
    target:tuple
    technology:int
    available:bool
    mode:tuple|None=None

def source_mode_signature(path,modes):
    i=path.source.mode
    if i>=len(modes):return None
    entry=modes[i]
    if entry.info!=1 or entry.index!=path.source.index or entry.adapter.key()!=path.source.adapter.key():return None
    src=entry.detail.source
    if not src.width or not src.height:return None
    # DISPLAYCONFIG_SOURCE_MODE is before DISPLAYCONFIG_ROTATION; desktop
    # coverage and GDI CAPTURE use logical width/height after quarter-turn.
    width,height=src.width,src.height
    if path.target.rotation in (2,4):width,height=height,width
    return (width,height,src.format,src.x,src.y,path.target.rotation,path.target.scaling)

def current_paths(*, all_paths=False):
    flags=1 if all_paths else ONLY_ACTIVE
    user=c.WinDLL('user32')
    get_size=user.GetDisplayConfigBufferSizes
    get_size.argtypes=(w.UINT,c.POINTER(w.UINT),c.POINTER(w.UINT))
    get_size.restype=w.LONG
    query=user.QueryDisplayConfig
    query.argtypes=(w.UINT,c.POINTER(w.UINT),c.POINTER(DisplayPath),c.POINTER(w.UINT),c.POINTER(ModeInfo),c.c_void_p)
    query.restype=w.LONG
    assert c.sizeof(DisplayPath)==72 and c.sizeof(ModeInfo)==64
    for _ in range(3):
        n,m=w.UINT(),w.UINT()
        rc=get_size(flags,c.byref(n),c.byref(m))
        if rc:raise OSError(f'GetDisplayConfigBufferSizes error={rc}')
        if n.value>64 or m.value>256:raise ValueError('Unbounded topology')
        table,modes=(DisplayPath*n.value)(),(ModeInfo*m.value)()
        rc=query(flags,c.byref(n),table,c.byref(m),modes,None)
        if rc==MORE_DATA:continue
        if rc:raise OSError(f'QueryDisplayConfig error={rc}')
        return [Path((*p.source.adapter.key(),p.source.index),(*p.target.adapter.key(),p.target.index),
                     p.target.tech,bool(p.target.available),source_mode_signature(p,modes[:m.value])) for p in table[:n.value]]
    raise OSError('Display topology changed continuously')

def enrolled_extended_target(rows,target):
    # The caller must explicitly enroll one proven adapter+target for this session.
    # Never infer approval from a connector name/technology, or fall back to the desktop.
    matches=[r for r in rows if r.target==target]
    if len(matches)!=1 or matches[0].technology!=INDIRECT_VIRTUAL or not matches[0].available:
        return None
    chosen=matches[0]
    if len([r for r in rows if r.source==chosen.source])!=1:
        return None # cloned output is not extension
    return chosen
