"""Read only active display identities and source geometries; no screen/DC access."""
import ctypes as c, json, sys
from ctypes import wintypes as w
from display_inventory import DisplayPath, ModeInfo, ONLY_ACTIVE, MORE_DATA
from windows_monitor_module import gdi_source_name, target_device_path
class DesktopMode(c.Structure):
    _fields_=[('width',w.UINT),('height',w.UINT),('pixel_format',c.c_int),('x',w.LONG),('y',w.LONG)]
def snapshot():
    user=c.WinDLL('user32')
    get_size=user.GetDisplayConfigBufferSizes
    get_size.argtypes=(w.UINT,c.POINTER(w.UINT),c.POINTER(w.UINT));get_size.restype=w.LONG
    query=user.QueryDisplayConfig
    query.argtypes=(w.UINT,c.POINTER(w.UINT),c.POINTER(DisplayPath),c.POINTER(w.UINT),c.POINTER(ModeInfo),c.c_void_p)
    query.restype=w.LONG
    for _ in range(3):
        n,m=w.UINT(),w.UINT()
        rc=get_size(ONLY_ACTIVE,c.byref(n),c.byref(m))
        if rc or not 1<=n.value<=64 or not 1<=m.value<=256:raise OSError('Cannot size active topology')
        paths,modes=(DisplayPath*n.value)(),(ModeInfo*m.value)()
        rc=query(ONLY_ACTIVE,c.byref(n),paths,c.byref(m),modes,None)
        if rc==MORE_DATA:continue
        if rc:raise OSError(f'Unable to query active topology: {rc}')
        result=[]
        for p in paths[:n.value]:
            src=(*p.source.adapter.key(),p.source.index); dst=(*p.target.adapter.key(),p.target.index)
            if p.source.mode>=m.value:raise OSError('Missing source mode')
            d=modes[p.source.mode]
            if d.info!=1 or d.index!=p.source.index or d.adapter.key()!=p.source.adapter.key():
                raise OSError('Source mode identity changed')
            mode=DesktopMode.from_buffer_copy(bytes(d.detail)[:c.sizeof(DesktopMode)])
            result.append(dict(source=src,target=dst,gdi=gdi_source_name(src),device=target_device_path(dst),technology=p.target.tech,
                               rotation=p.target.rotation,width=mode.width,height=mode.height,x=mode.x,y=mode.y))
        return sorted(result,key=lambda row:row['target'])
    raise OSError('Topology changed repeatedly')
if __name__=='__main__':
    print(json.dumps(snapshot(),indent=2))
