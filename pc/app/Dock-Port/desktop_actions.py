"""Actions on immediate items in the user's Windows Desktop folder."""
import ctypes as c
from ctypes import wintypes as w
from pathlib import Path
import os
import subprocess
from PySide6.QtCore import QStandardPaths

class ExecuteInfo(c.Structure):
    _fields_=[("cbSize",w.DWORD),("fMask",w.ULONG),("hwnd",w.HWND),
              ("lpVerb",w.LPCWSTR),("lpFile",w.LPCWSTR),("lpParameters",w.LPCWSTR),
              ("lpDirectory",w.LPCWSTR),("nShow",c.c_int),("hInstApp",w.HINSTANCE),
              ("lpIDList",c.c_void_p),("lpClass",w.LPCWSTR),("hkeyClass",w.HKEY),
              ("dwHotKey",w.DWORD),("hIconOrMonitor",w.HANDLE),("hProcess",w.HANDLE)]

_execute=c.WinDLL("shell32",use_last_error=True).ShellExecuteExW
_execute.argtypes=[c.POINTER(ExecuteInfo)]
_execute.restype=w.BOOL

def shell_action(target, verb=None):
    info=ExecuteInfo()
    info.cbSize=c.sizeof(info)
    info.fMask=(0xC if verb=="properties" else 0)|0x400|0x100
    info.lpVerb=verb
    info.lpFile=str(target)
    info.nShow=1
    return bool(_execute(c.byref(info)))

def desktop_path():
    return Path(QStandardPaths.writableLocation(QStandardPaths.StandardLocation.DesktopLocation))

def entries():
    try:
        entries=[p for p in desktop_path().iterdir()
                 if not (getattr(p.lstat(),"st_file_attributes",0)&6)]
    except OSError:
        return []
    return [{"name":p.name,"title":p.stem if p.suffix.lower()==".lnk" else p.name}
            for p in sorted(entries,key=lambda p:p.name.casefold())[:18]]

def desktop_item(name):
    if not name or name in (".","..") or any(s in name for s in ("/","\\",":","\0")):
        return None
    path=desktop_path()/name
    try:
        return path if path.exists() and not (getattr(path.lstat(),"st_file_attributes",0)&6) else None
    except OSError:
        return None

def show_folder(item=None):
    explorer=Path(os.environ["WINDIR"])/"explorer.exe"
    try:
        subprocess.Popen([str(explorer),"/select,"+str(item)] if item else
                         [str(explorer),str(desktop_path())],creationflags=subprocess.CREATE_NO_WINDOW)
        return True
    except OSError:
        return False

SETTINGS={"display":"ms-settings:display","personalize":"ms-settings:personalization",
          "sound":"ms-settings:sound","taskbar":"ms-settings:taskbar"}
