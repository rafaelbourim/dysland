"""Reuse ABI declarations only. No topology, name, registry or signature cache."""
import ctypes as c,time
from ctypes import wintypes as w
from fresh_ccd_single_query import FreshCCD
from amyuni_provenance import AdapterName,select_amyuni
from windows_monitor_module import DeviceHeader,TargetName,SourceName
from display_inventory import Luid
from active_session import fit_capture

user=c.WinDLL('user32')
info=user.DisplayConfigGetDeviceInfo
info.argtypes=(c.POINTER(DeviceHeader),)
info.restype=w.LONG
paths=FreshCCD()

def lookup(kind,identity):
    hi,lo,index=identity
    record=(None,SourceName,TargetName,AdapterName)[kind if kind!=4 else 3]()
    record.header=DeviceHeader(kind,c.sizeof(record),Luid(lo,hi),0 if kind==4 else index)
    if info(c.cast(c.byref(record),c.POINTER(DeviceHeader))):raise OSError('CCD identity unavailable')
    value=record.name if kind==1 else record.path
    if not value:raise OSError('empty identity')
    return value

def valid(binding,offer):
    if time.monotonic()>=binding.until:return False
    adapters={}
    names={}
    def adapter(key):
        if key[:2] not in adapters:adapters[key[:2]]=lookup(4,key).casefold()
        return adapters[key[:2]]
    def target(key):
        if key not in names:names[key]=lookup(2,key)
        return names[key]
    row=select_amyuni(paths(),adapter=adapter,target_name=target)
    return bool(row and row.target==offer.target==binding.target and row.source==binding.source
        and row.mode==offer.mode==binding.mode and fit_capture(row.mode)==offer.geometry
        and lookup(1,row.source)==binding.name and target(row.target)==binding.target_path
        and time.monotonic()<binding.until)
