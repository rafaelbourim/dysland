"""Read-only Amyuni 2.0.0.1 provenance. Does not authorize capture."""
import ctypes as c, hashlib, os, re, winreg
from ctypes import wintypes as w
from pathlib import Path
from display_inventory import current_paths, Luid
from windows_monitor_module import DeviceHeader, target_device_path
HASH="a8750ca15a86742f3012886c9932bb974158cd2d9779cf891c730d976a47726a"
GPU_CLASS="{4d36e968-e325-11ce-bfc1-08002be10318}"
ADAPTER_GUID="{5b45201d-f2f2-4f3b-85bb-30ff1f953599}"
class AdapterName(c.Structure):
    _fields_=[("header",DeviceHeader),("path",w.WCHAR*128)]

def adapter_name(identity):
    hi,lo,_=identity
    record=AdapterName()
    record.header=DeviceHeader(4,c.sizeof(AdapterName),Luid(lo,hi),0)
    f=c.WinDLL("user32").DisplayConfigGetDeviceInfo
    f.argtypes=(c.POINTER(DeviceHeader),);f.restype=w.LONG
    if f(c.cast(c.byref(record),c.POINTER(DeviceHeader))): raise OSError("Adapter not available")
    return record.path.casefold()

def read_values(path,*fields):
    with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE,path) as key:
        return tuple(winreg.QueryValueEx(key,f)[0] for f in fields)

def approved_instance(number):
    control="SYSTEM\\CurrentControlSet\\"
    hw,service,driver,cls=read_values(control+"Enum\\ROOT\\DISPLAY\\"+number,"HardwareID","Service","Driver","ClassGUID")
    if [h.casefold() for h in hw]!=["usbmmidd"] or cls.casefold()!=GPU_CLASS or service.casefold()!="wudfrd" or not re.fullmatch(re.escape(GPU_CLASS)+r"\\[0-9]{4}",driver.casefold()): return False
    inf,provider,version,device=read_values(control+"Control\\Class\\"+driver,"InfPath","ProviderName","DriverVersion","MatchingDeviceId")
    if not re.fullmatch(r"oem[0-9]+\.inf",inf.casefold()) or (provider.casefold(),version,device.casefold())!=("amyuni","2.0.0.1","usbmmidd"): return False
    data=(Path(os.environ["SystemRoot"])/"INF"/inf).read_bytes()
    return hashlib.sha256(data).hexdigest()==HASH

def select_amyuni(rows, adapter=adapter_name, check=approved_instance, target_name=target_device_path):
    matches=[]
    for row in rows:
        if not row.available or row.mode is None or row.technology not in (5,17): continue
        if len([r for r in rows if r.source==row.source])!=1 or len([r for r in rows if r.target==row.target])!=1: continue
        try:
            path=adapter(row.source)
            if adapter(row.target)!=path: continue
            number=re.fullmatch(re.escape("\\\\?\\root#display#")+r"([0-9]{4})#"+re.escape(ADAPTER_GUID),path)
            if not number or not check(number[1]): continue
            if not target_name(row.target).casefold().startswith("\\\\?\\display#default_monitor#"): continue
        except (OSError,TypeError,ValueError,KeyError,AttributeError):
            continue
        matches.append(row)
    return matches[0] if len(matches)==1 else None

if __name__=="__main__":
    row=select_amyuni(current_paths())
    print({"approved_independent_amyuni": bool(row), "geometry": row.mode[:2] if row else None, "capture_calls":0,"input_calls":0,"pairing":False})
