"""Read-only physical display mode. No fallback to another monitor."""
import ctypes as c
import re
import sys
from ctypes import wintypes as w

class Mode(c.Structure):
    _fields_=[("device",w.WCHAR*32),("spec",w.WORD),("driver",w.WORD),
              ("size",w.WORD),("extra",w.WORD),("fields",w.DWORD),
              ("union_data",c.c_byte*16),("print_data",w.SHORT*5),
              ("form",w.WCHAR*32),("dpi",w.WORD),("bpp",w.DWORD),
              ("width",w.DWORD),("height",w.DWORD),("flags",w.DWORD),
              ("hz",w.DWORD),("unused",w.DWORD*8)]

def current_mode(device):
    """device is a Qt/GDI display identifier, or None for explicit primary."""
    if sys.platform!="win32":
        return None
    if device is not None and not re.fullmatch(r"\\\\\.\\DISPLAY[1-9][0-9]{0,5}",device,re.I):
        return None
    if c.sizeof(Mode)!=220:
        return None
    get=c.WinDLL("user32").EnumDisplaySettingsW
    get.argtypes=[w.LPCWSTR,w.DWORD,c.POINTER(Mode)]
    get.restype=w.BOOL
    m=Mode();m.size=c.sizeof(Mode)
    if not get(device,0xffffffff,c.byref(m)) or not m.width or not m.height:
        return None
    return m.width,m.height,m.hz if m.hz>1 else 0

def label(mode):
    if mode is None:
        return "Modo de tela indisponível"
    w,h,hz=mode
    return f"{w} × {h} px"+(f" · {hz} Hz" if hz else "")

class MonitorInfo(c.Structure):
    _fields_=[("size",w.DWORD),("monitor",w.RECT),("work",w.RECT),
              ("flags",w.DWORD),("device",w.WCHAR*32)]

def monitor_info(handle):
    if sys.platform!="win32" or not handle:
        return None
    get=c.WinDLL("user32").GetMonitorInfoW
    get.argtypes=[w.HMONITOR,c.POINTER(MonitorInfo)];get.restype=w.BOOL
    info=MonitorInfo();info.size=c.sizeof(info)
    return info if get(handle,c.byref(info)) else None

def native_display_for_window(hwnd):
    """Never guesses a nearest monitor for a detached/nonintersecting HWND."""
    if sys.platform!="win32" or not hwnd:
        return None
    find=c.WinDLL("user32").MonitorFromWindow
    find.argtypes=[w.HWND,w.DWORD];find.restype=w.HMONITOR
    info=monitor_info(find(hwnd,0))
    return info.device if info else None

def native_mode_for_window(hwnd):
    device=native_display_for_window(hwnd)
    return current_mode(device) if device is not None else None

def native_displays():
    """Only geometry and the display interface names; no capture or content."""
    if sys.platform!="win32":
        return []
    found=[]
    callback=c.WINFUNCTYPE(w.BOOL,w.HMONITOR,w.HDC,c.POINTER(w.RECT),w.LPARAM)
    @callback
    def each(handle,dc,rect,lparam):
        info=monitor_info(handle)
        if info:
            box=info.monitor
            found.append((info.device,(box.left,box.top,box.right-box.left,box.bottom-box.top),bool(info.flags&1)))
        return True
    enum=c.WinDLL("user32").EnumDisplayMonitors
    enum.argtypes=[w.HDC,c.POINTER(w.RECT),callback,w.LPARAM];enum.restype=w.BOOL
    return found if enum(None,None,each,0) else []

def window_display(view,primary):
    # A native HWND is authoritative. The fallback is scoped to the explicitly
    # primary screen; a secondary screen can never inherit primary values.
    from PySide6.QtGui import QGuiApplication
    screen=view.screen()
    if screen is None:return None
    if QGuiApplication.platformName()=="windows":
        result=native_mode_for_window(int(view.winId()))
        if result is not None:return result
    return current_mode(screen.name()) or (current_mode(None) if screen==primary else None)
