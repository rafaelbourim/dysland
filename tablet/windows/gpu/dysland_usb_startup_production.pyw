"""Per-user background offer for an explicitly enrolled Galaxy, no automatic capture."""
import ctypes as c, json, re, subprocess, sys, time
from ctypes import wintypes as w
from pathlib import Path
from threading import Thread, Event
sys.path.insert(0,str(Path(__file__).resolve().parent))
RUNTIME=Path(__file__).resolve().parents[1]
sys.path.append(str(RUNTIME))
import normal_59713_host as gpu_host
from normal_59713_host import run_usb, unlocked
from dysland_usb import host_tools
from guarded_normal_offer_pilot import production_gpu

ROOT=RUNTIME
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

def report_input(state,message=None):
    # Do not log keys, text, coordinates, certificate pins, tokens or peer metadata.
    log=DATA/'input-offer.log'
    try:
        if log.exists() and log.stat().st_size>16384:log.unlink()
        with log.open('a',encoding='utf-8') as f:
            f.write(json.dumps({'at':int(time.time()),'state':state,'message':message})+'\n')
    except OSError:
        pass

def run():
    if not ENROLLMENT.is_file() or STOP.exists():return 0
    serial=json.loads(ENROLLMENT.read_text(encoding='utf-8')).get('usb_serial','')
    if not re.fullmatch(r"[A-Za-z0-9_-]{4,64}",serial):return 2
    gpu_host.ADB,gpu_host.OPENSSL=host_tools(DATA/"host-paths.json")
    from dysland_input_startup import run_worker as run_input_worker
    from ensure_virtual_at_usb import VirtualStartup
    kernel=c.WinDLL("kernel32",use_last_error=True)
    kernel.CreateMutexW.argtypes=(c.c_void_p,w.BOOL,w.LPCWSTR)
    kernel.CreateMutexW.restype=w.HANDLE
    kernel.CloseHandle.argtypes=(w.HANDLE,)
    mutex=kernel.CreateMutexW(None,False,r"Local\DyslandUsbOfferV1")
    if not mutex:return 3
    if c.get_last_error()==183:
        kernel.CloseHandle(mutex)
        return 0
    cpu_stop=Event()
    pilot=production_gpu(report,cpu_stop)
    input_worker=Thread(target=run_input_worker,args=(DATA,STOP,report_input),
                        name='Dysland USB Input',daemon=True)
    input_worker.start()
    preparer=VirtualStartup()
    last=None
    try:
        while not STOP.exists():
            try:
                if not unlocked():
                    if last!="locked":report("locked")
                    last="locked"
                else:
                    preparer.prepare(serial,report)
                    if not preparer.current():
                        # A missing target is not a USB authorization failure.
                        time.sleep(3)
                        continue
                    run_usb(approved=True,open_app=True,notify=report,stop_file=STOP,
                            background=True,expected_serial=serial,isolated_pilot=pilot,
                            adb=gpu_host.ADB,openssl=gpu_host.OPENSSL)
                    last=None
            except (OSError,EOFError,ValueError,subprocess.SubprocessError) as error:
                # No command arguments or pairing secret go into persistent logs.
                label=type(error).__name__
                if label!=last: report("waiting_usb",label)
                last=label
            time.sleep(3)
    finally:
        cpu_stop.set()
        kernel.CloseHandle(mutex)
    return 0

if __name__=='__main__':
    if sys.argv[1:]:raise SystemExit("No arguments expected")
    sys.exit(run())
