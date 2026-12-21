"""Per-user background offer for an explicitly enrolled Galaxy, no automatic capture."""
import ctypes as c, json, re, subprocess, sys, time
from ctypes import wintypes as w
from pathlib import Path
from dysland_usb import run_usb, unlocked

ROOT=Path(__file__).resolve().parent
DATA=ROOT/'usb-settings'
ENROLLMENT=DATA/'galaxy.json'
STOP=DATA/'disabled'
LOG=DATA/'offer.log'

def report(state,message=None):
    try:
        if LOG.exists() and LOG.stat().st_size>16384: LOG.unlink()
        with LOG.open('a',encoding='utf-8') as f:
            f.write(json.dumps({"at":int(time.time()),"state":state,"message":message},ensure_ascii=False)+'\n')
    except OSError:
        pass

def run():
    if not ENROLLMENT.is_file() or STOP.exists():return 0
    serial=json.loads(ENROLLMENT.read_text(encoding='utf-8')).get('usb_serial','')
    if not re.fullmatch(r"[A-Za-z0-9_-]{4,64}",serial):return 2
    kernel=c.WinDLL("kernel32",use_last_error=True)
    kernel.CreateMutexW.argtypes=(c.c_void_p,w.BOOL,w.LPCWSTR)
    kernel.CreateMutexW.restype=w.HANDLE
    kernel.CloseHandle.argtypes=(w.HANDLE,)
    mutex=kernel.CreateMutexW(None,False,r"Local\DyslandUsbOfferV1")
    if not mutex:return 3
    if c.get_last_error()==183:
        kernel.CloseHandle(mutex)
        return 0
    last=None
    try:
        while not STOP.exists():
            try:
                if not unlocked():
                    if last!="locked":report("locked")
                    last="locked"
                else:
                    run_usb(approved=True,open_app=True,notify=report,stop_file=STOP,
                            background=True,expected_serial=serial)
                    last=None
            except (OSError,EOFError,ValueError,subprocess.SubprocessError) as error:
                # No command arguments or pairing secret go into persistent logs.
                label=type(error).__name__
                if label!=last: report("waiting_usb",label)
                last=label
            time.sleep(3)
    finally:
        kernel.CloseHandle(mutex)
    return 0

if __name__=='__main__':
    if sys.argv[1:]:raise SystemExit("No arguments expected")
    from runpy import run_path
    run_path(str(ROOT/'gpu'/'dysland_usb_startup_production.pyw'),run_name='__main__')
