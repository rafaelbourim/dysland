"""Separate keyboard worker. Sharing the startup process never blocks Monitor."""
import ctypes as c,json,re,subprocess,time
from ctypes import wintypes as w
from normal_59713_host import unlocked
from dysland_input_host import serve_offer

def run_worker(settings,stop_file,report):
    try:
        serial=json.loads((settings/'galaxy.json').read_text(encoding='utf-8')).get('usb_serial','')
    except (OSError,ValueError,AttributeError):
        return 2
    if not re.fullmatch(r'[A-Za-z0-9_-]{4,64}',serial) or stop_file.exists():return 2
    kernel=c.WinDLL('kernel32',use_last_error=True)
    kernel.CreateMutexW.argtypes=(c.c_void_p,w.BOOL,w.LPCWSTR)
    kernel.CreateMutexW.restype=w.HANDLE
    kernel.CloseHandle.argtypes=(w.HANDLE,)
    mutex=kernel.CreateMutexW(None,False,r'Local\DyslandUsbInputV1')
    if not mutex:return 3
    already_exists=c.get_last_error()==183
    if already_exists:
        kernel.CloseHandle(mutex)
        return 0
    allowed=lambda:not stop_file.exists() and unlocked()
    last=None
    try:
        while not stop_file.exists():
            if not allowed():
                time.sleep(2)
                continue
            try:
                serve_offer(serial,settings,allowed,report)
                last=None
            except (OSError,ValueError,EOFError,subprocess.SubprocessError) as exc:
                label=type(exc).__name__
                if label!=last:report('input_waiting_usb',label)
                last=label
            time.sleep(3)
    finally:
        kernel.CloseHandle(mutex)
    return 0
