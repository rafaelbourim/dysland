"""Core Audio read-only endpoint. Only Get calls and Release."""
import ctypes as c
import math
import sys
from uuid import UUID

def guid(value):
    return (c.c_ubyte*16).from_buffer_copy(UUID(value).bytes_le)

def method(p,index,ret,*args):
    slot=c.cast(p,c.POINTER(c.POINTER(c.c_void_p))).contents[index]
    return c.WINFUNCTYPE(ret,c.c_void_p,*args)(slot)

def read_output():
    if sys.platform!="win32":
        return (-1,False)
    ole=c.WinDLL("ole32",use_last_error=True)
    ole.CoInitializeEx.argtypes=[c.c_void_p,c.c_ulong]
    ole.CoInitializeEx.restype=c.c_long
    ole.CoUninitialize.argtypes=[];ole.CoUninitialize.restype=None
    ole.CoCreateInstance.argtypes=[c.c_void_p,c.c_void_p,c.c_ulong,c.c_void_p,c.POINTER(c.c_void_p)]
    ole.CoCreateInstance.restype=c.c_long
    hr=ole.CoInitializeEx(None,2)
    if hr<0 and hr!=-2147417850:  # Existing COM apartment.
        return (-1,False)
    enum,device,volume=(c.c_void_p() for _ in range(3))
    try:
        if ole.CoCreateInstance(guid("bcde0395-e52f-467c-8e3d-c4579291692e"),None,1,guid("a95664d2-9614-4f35-a746-de8db63617e6"),c.byref(enum))<0:
            return (-1,False)
        if method(enum,4,c.c_long,c.c_int,c.c_int,c.POINTER(c.c_void_p))(enum,0,1,c.byref(device))<0:
            return (-1,False)
        if method(device,3,c.c_long,c.c_void_p,c.c_ulong,c.c_void_p,c.POINTER(c.c_void_p))(device,guid("5cdf2c82-841e-4546-9722-0cf74078229a"),1,None,c.byref(volume))<0:
            return (-1,False)
        level=c.c_float();mute=c.c_int()
        if method(volume,9,c.c_long,c.POINTER(c.c_float))(volume,c.byref(level))<0:
            return (-1,False)
        if method(volume,15,c.c_long,c.POINTER(c.c_int))(volume,c.byref(mute))<0 or not math.isfinite(level.value):
            return (-1,False)
        return (max(0,min(100,round(level.value*100))),bool(mute.value))
    finally:
        for p in (volume,device,enum):
            if p:method(p,2,c.c_ulong)(p)
        if hr>=0:ole.CoUninitialize()
