"""One exact, already enumerated Amyuni target; no new device and no generic display switch."""
import ctypes as c,re,time
from ctypes import wintypes as w
from display_inventory import DisplayPath,ModeInfo,source_mode_signature
from amyuni_provenance import adapter_name,approved_instance,ADAPTER_GUID
from windows_monitor_module import target_device_path
u=c.WinDLL('user32')
u.GetDisplayConfigBufferSizes.argtypes=(w.UINT,c.POINTER(w.UINT),c.POINTER(w.UINT))
u.QueryDisplayConfig.argtypes=(w.UINT,c.POINTER(w.UINT),c.POINTER(DisplayPath),c.POINTER(w.UINT),c.POINTER(ModeInfo),c.c_void_p)
u.SetDisplayConfig.argtypes=(w.UINT,c.POINTER(DisplayPath),w.UINT,c.POINTER(ModeInfo),w.UINT)
def read(flags):
 for _ in range(3):
  n,m=w.UINT(),w.UINT()
  rc=u.GetDisplayConfigBufferSizes(flags,c.byref(n),c.byref(m))
  if rc or n.value>100 or m.value>256: raise OSError('size',rc)
  paths,modes=(DisplayPath*n.value)(),(ModeInfo*m.value)()
  rc=u.QueryDisplayConfig(flags,c.byref(n),paths,c.byref(m),modes,None)
  if rc==122: continue
  if rc: raise OSError('query',rc)
  return paths[:n.value],modes[:m.value]
 raise OSError('topology unstable')
def ids(z):return (*z.adapter.key(),z.index)
def proven(p):
 if not p.target.available or p.target.tech not in (5,17):return False
 name=adapter_name(ids(p.target))
 key=re.search(r'root#display#([0-9]{4})#',name)
 return bool(key and name.endswith(ADAPTER_GUID) and approved_instance(key[1]) and
             adapter_name(ids(p.source))==name and 'default_monitor#' in target_device_path(ids(p.target)).casefold())
def sig(paths,modes):
 return {(ids(p.source),ids(p.target),p.target.tech,source_mode_signature(p,modes),
          p.target.refresh.first,p.target.refresh.second,p.target.scan,p.target.rotation,p.target.scaling,
          bytes(modes[p.target.mode].detail) if p.target.mode<len(modes) else None) for p in paths}

def extend_only_existing(eligible):
 paths,modes=read(2)
 if not 1<=len(paths)<=2 or any(proven(p) or not source_mode_signature(p,modes) for p in paths):raise RuntimeError('unexpected active state')
 original=sig(paths,modes)
 candidates=[p for p in read(1)[0] if proven(p)]
 if len({ids(p.target) for p in candidates})!=1:raise RuntimeError('ambiguous exact target')
 x=max(row[3][3]+row[3][0] for row in original)
 for item in sorted(candidates,key=lambda p:p.source.index):
  p=DisplayPath.from_buffer_copy(bytes(item))
  p.flags=1;p.source.mode=len(modes);p.target.mode=0xffffffff
  p.target.rotation=1;p.target.scaling=1;p.target.scan=0
  p.target.refresh.first=p.target.refresh.second=0
  entry=ModeInfo();entry.info=1;entry.index=p.source.index;entry.adapter=p.source.adapter
  m=entry.detail.source
  m.width=1920;m.height=1080;m.format=4;m.x=x;m.y=0
  nextp=(DisplayPath*(len(paths)+1))(*paths,p);nextm=(ModeInfo*(len(modes)+1))(*modes,entry)
  rc=u.SetDisplayConfig(len(nextp),nextp,len(nextm),nextm,0x20|0x40)
  if not rc: break
 else:raise RuntimeError('Could not validate without allowing changes to physical display modes')

 from active_session import discovery
 if not eligible() or discovery(): return False
 if sig(*read(2))!=original:raise RuntimeError('Physical displays changed; no apply')
 oldp=(DisplayPath*len(paths))(*paths); oldm=(ModeInfo*len(modes))(*modes)
 preids={(ids(path.source),ids(path.target)) for path in paths}
 exact=(ids(p.source),ids(p.target))
 rc=u.SetDisplayConfig(len(nextp),nextp,len(nextm),nextm,0x80|0x20)
 if rc:raise OSError('Targeted apply',rc)
 v=None
 for _ in range(8):
  time.sleep(.35)
  np,nm=read(2)
  v=discovery()
  if v: break
 newids={(ids(z.source),ids(z.target)) for z in np}
 phys=sig([z for z in np if not proven(z)],nm)
 same=phys==original
 verified=bool(v and v.target==exact[1] and newids==preids|{exact} and same)
 if not verified:
  if newids in (preids,preids|{exact}) and not same:
   restore=u.SetDisplayConfig(len(oldp),oldp,len(oldm),oldm,0x80|0x20)
   if restore or sig(*read(2))!=original: raise OSError('Physical snapshot restore failed',restore)
  elif newids==preids|{exact}:
   restore=u.SetDisplayConfig(len(oldp),oldp,len(oldm),oldm,0x80|0x20)
   if restore or sig(*read(2))!=original: raise OSError('Virtual snapshot restore failed',restore)
  raise RuntimeError('Unexpected result')
 return True
