"""One fresh Windows CCD query per observation; only buffers and ABI bindings reused."""
import ctypes as c,threading
from ctypes import wintypes as w
from display_inventory import DisplayPath,ModeInfo,Path,source_mode_signature,ONLY_ACTIVE
class FreshCCD:
    def __init__(self, query=None):
        if query is None:
            query=c.WinDLL('user32').QueryDisplayConfig
            query.argtypes=(w.UINT,c.POINTER(w.UINT),c.POINTER(DisplayPath),c.POINTER(w.UINT),c.POINTER(ModeInfo),c.c_void_p)
            query.restype=w.LONG
        if c.sizeof(DisplayPath)!=72 or c.sizeof(ModeInfo)!=64:raise RuntimeError('CCD layout invalid')
        self.query=query
        self.local=threading.local()
    def __call__(self):
        if not hasattr(self.local,'buffers'):
            self.local.buffers=((DisplayPath*64)(),(ModeInfo*256)())
        table,modes=self.local.buffers
        n,m=w.UINT(len(table)),w.UINT(len(modes))
        rc=self.query(ONLY_ACTIVE,c.byref(n),table,c.byref(m),modes,None)
        if rc or n.value>len(table) or m.value>len(modes):raise OSError(f'CCD fresh observation refused: {rc}')
        bounded=modes[:m.value]
        return [Path((*p.source.adapter.key(),p.source.index),
          (*p.target.adapter.key(),p.target.index),p.target.tech,bool(p.target.available),
          source_mode_signature(p,bounded)) for p in table[:n.value]]

if __name__=='__main__':
    import time,statistics
    from display_inventory import current_paths
    from active_session import discovery
    from dysland_usb import unlocked
    virtual=discovery()
    if not virtual or virtual.mode[:2]!=(1920,1200) or not unlocked():raise PermissionError('No exact unlocked virtual target')
    a=current_paths();f=FreshCCD();b=f()
    if a!=b:raise PermissionError('Snapshot differs')
    times={'old':[],'new':[]}
    for arm in ('old','new','new','old'):
        fn=current_paths if arm=='old' else f
        for _ in range(12):
            t=time.perf_counter();value=fn()
            times[arm].append(1000*(time.perf_counter()-t))
            if value!=a:raise PermissionError('Fresh topology drift')
            time.sleep(.005)
    print({k:(len(v),round(statistics.median(v),3),round(sorted(v)[int(.95*(len(v)-1))],3)) for k,v in times.items()})
