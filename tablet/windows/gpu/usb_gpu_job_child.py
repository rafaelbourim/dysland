import threading
import sys
from avc_idle_pipe import Packet,encode,pull_refresh,encode_idle
CONTROL_LOCK=threading.Lock()
CONTROL_GENERATION=[0]
"""Exact-target isolated count-only WGC+encode. No raw image retention, transport or USB changes."""
from pathlib import Path
import ctypes as c,subprocess,sys,time,statistics,re
from ctypes import wintypes as w
from contextlib import ExitStack
root=Path(__file__).resolve().parents[1]
live=root
def trial(pid, combined, expected_target, expected_mode):
    sys.path.append(str(live))
    from private_avc_pipe import Unit,encode_packet
    from active_session import discovery, fit_capture
    from fresh_ccd_single_query import FreshCCD
    current_paths=FreshCCD()
    from amyuni_provenance import select_amyuni,adapter_name
    from windows_monitor_module import gdi_source_name,target_device_path
    from checkpoint_topology import snapshot
    from normal_59713_host import unlocked
    from windows_monitor_module import BoundDisplaySource
    import cadence_native
    from startup_native_trace_overlay import load_backend,span
    _backend=load_backend(cadence_native)
    from epoch_seam import Epoch,Surface
    from frame_unavailable import NoFreshFrame
    offer=discovery()
    if not offer:raise PermissionError('Exact Amyuni required')
    from gpu_orientation_contract import select_gpu_profile
    (src_w,src_h),output=select_gpu_profile(int(offer.mode[0]<offer.mode[1]),offer.mode)
    if output!=(offer.geometry.width,offer.geometry.height):raise PermissionError('Exact portrait output mismatch')
    if offer.target!=expected_target or offer.mode!=expected_mode:raise PermissionError("Parent exact target differs")
    baseline=snapshot()
    if not unlocked():raise PermissionError('Windows locked')
    class GeometryOnly:
        def __init__(self,b):self.geometry=b.geometry
        def close(self):pass
    print('WGC_BOOT exact_target',file=sys.stderr,flush=True)
    with ExitStack() as s:
        lease=s.enter_context(BoundDisplaySource(offer.target,offer.geometry,GeometryOnly,user_confirmed=True,
                                                allow_amyuni=True,duration=None))
        nextnet=0
        stats={}
        proof_time=[0.,0]
        def add(k,v):stats.setdefault(k,[]).append(v*1000)
        b=lease.binding
        from traced_exact_proof import valid as prove_display
        def coherent():return prove_display(b,offer)
        def check():
            nonlocal nextnet
            t=time.perf_counter()
            failure=not unlocked() or not (coherent() if combined else lease.still_valid() and discovery()==offer)
            proof_time[0]+=time.perf_counter()-t;proof_time[1]+=1
            if failure:
                raise PermissionError('Exact signed target changed')
            now=time.monotonic()
            if now>=nextnet:
                nextnet=now+.25
        generation=seq=misses=0
        config={}
        last=None
        began=time.monotonic()
        report=began
        def event(stage,done):
            print("WGC_PROGRESS",stage,int(done),seq,time.monotonic_ns(),file=sys.stderr,flush=True)
        last_idle=began
        has_video=False
        while True:
            print('WGC_BOOT opening_backend',file=sys.stderr,flush=True)
            with _backend(b,check) as gpu:
                print('WGC_BOOT backend_ready',file=sys.stderr,flush=True)
                epoch=Epoch(None,None,offer.target,offer.mode,src_w,src_h,gpu.device)
                def require_owned_surface(x,fmt):
                    if not (type(x) is Surface and x.device is gpu.device and x.epoch is epoch
                        and (x.width,x.height,x.format)==(*(output if fmt=="NV12" else (src_w,src_h)),fmt) and x.value is not None):
                        raise PermissionError('GPU ownership')
                while True:
                    with CONTROL_LOCK:want=CONTROL_GENERATION[0]
                    if want!=generation:
                        if want!=generation+1:raise PermissionError('epoch')
                        # Same device/format: ask the live encoder for a complete IDR.
                        # Never resume the dependency chain on a P frame.
                        generation,seq=want,0
                    t=time.perf_counter
                    base=proof_time[0]
                    a=t()
                    event("proof",False)
                    check()
                    event("acquire",False)
                    try:f=gpu.acquire_owned(epoch)
                    except NoFreshFrame:
                        misses+=1
                        event("no_fresh",True)
                        now=time.monotonic()
                        if has_video and now-last_idle>=.12:
                            check()
                            sys.stdout.buffer.write(encode_idle(generation,seq,time.monotonic_ns()))
                            sys.stdout.buffer.flush()
                            last_idle=now
                        time.sleep(.008)
                        continue
                    event("acquire",True)
                    require_owned_surface(f,'BGRA8')
                    if last is not None and f.timestamp<=last:raise PermissionError('timestamp')
                    last=f.timestamp
                    q=t()
                    event("convert",False)
                    nv=gpu.convert(f)
                    event("convert",True)
                    require_owned_surface(nv,'NV12')
                    if nv.timestamp!=last:raise PermissionError('timestamp changed')
                    check()
                    r=t()
                    ready=time.monotonic_ns()
                    event("encode",False)
                    if seq==0 and generation==0:
                        with span("first_encoded_access_unit"):
                            data=gpu.encode(nv,True)
                    else:data=gpu.encode(nv,seq%30==0)
                    event("encode",True)
                    e=t()
                    check()
                    units=[u for u in re.split(rb'\x00\x00(?:\x00)?\x01',data)[1:] if u]
                    kinds={u[0]&31 for u in units}
                    for u in units:
                        if u[0]&31 in (7,8):config[u[0]&31]=u
                    if 5 in kinds and not kinds.intersection({7,8}) and set(config)=={7,8}:
                        data=b''.join(b'\0\0\0\1'+config[k] for k in (7,8))+data
                        kinds.update(config)
                    if not kinds&{1,5} or (seq%30==0 and 5 not in kinds) or (not seq and not {5,7,8}<=kinds):
                        raise PermissionError('missing AVC refresh')
                    wire=encode(Packet(generation,seq,last,ready,data))
                    p=t()
                    event("pipe",False)
                    sys.stdout.buffer.write(wire)
                    sys.stdout.buffer.flush()
                    event("pipe",True)
                    if seq==0 and generation==0:print('WGC_BOOT first_access_unit',file=sys.stderr,flush=True)
                    end=t()
                    for k,x in zip(('acquire_copy','convert_check','encode','pipe','proof_inclusive'),
                                   (q-a,r-q,e-r,end-p,proof_time[0]-base)):add(k,x)
                    seq+=1
                    has_video=True
                    last_idle=time.monotonic()
                    if time.monotonic()-report>=5:
                        print('GPU ms p50/p95', {k:[round(statistics.median(v),2),round(sorted(v)[int(.95*(len(v)-1))],2)] for k,v in stats.items()},'empty',misses,file=sys.stderr,flush=True)
                        stats.clear()
                        misses=0
                        report=time.monotonic()
    if snapshot()!=baseline:raise PermissionError('topology')
def authenticated_child():
    import json,os,threading
    print('WGC_BOOT child_python',file=sys.stderr,flush=True)
    line=sys.stdin.buffer.readline(258)
    if len(line)>257 or not line.endswith(b'\n'):raise PermissionError('Private pilot declaration invalid')
    values=json.loads(line)
    if type(values) is not list or len(values)!=2:raise PermissionError('Private pilot declaration invalid')
    target,mode=values
    if (type(target) is not list or len(target)!=3 or not all(type(v) is int for v in target)
        or type(mode) is not list or len(mode)!=7 or mode[:2] not in ([1920,1200],[1200,1920]) or not all(type(v) is int for v in mode)):
        raise PermissionError('Private pilot declaration malformed')
    def parent_life():
        current=0
        while True:
            try:next_gen=pull_refresh(sys.stdin.buffer,current)
            except Exception:os._exit(4)
            with CONTROL_LOCK: CONTROL_GENERATION[0]=next_gen
            current=next_gen

    threading.Thread(target=parent_life,daemon=True).start()
    trial(None,True,tuple(target),tuple(mode))
if __name__=='__main__':
    try:authenticated_child()
    except (PermissionError,OSError,ValueError,ImportError,RuntimeError) as error:
        print("WGC_BOOT_FAIL "+type(error).__name__,file=sys.stderr,flush=True)
        raise SystemExit(6)
