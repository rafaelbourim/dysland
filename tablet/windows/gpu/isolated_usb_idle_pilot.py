"""Isolated opt-in WGC host path; imported only by the isolated host copy."""
from contextlib import suppress
from time import monotonic,sleep
import math,json, subprocess, sys, ctypes as c, threading
from boot_stage_budget import BootBudget
from ctypes import wintypes as w
from pathlib import Path
from test_owned_sidecar import Extended
from avc_idle_pipe import ResetPipe
from native_stage_trace import Progress
from authenticated_canary_commit_fixture import Accepted,OneShot

class CanaryEnded(ConnectionAbortedError):pass
class LocalStartupFailure(OSError):pass
class LocalStartupTimeout(TimeoutError):pass

class IsolatedPilot:
    def __init__(self, spawn=None, *, startup_budget=2):
        self.startup_budget=startup_budget
        self.one_shot=OneShot(Accepted)
        self.one_shot.arm_for(120)
        self.spawn=spawn or start_job
    def after_auth(self, *, tls, attempt, expected, allowed, control, duration, notify,
                   verification=None, axis=0, switch_deadline=None, accept_pts=None, first_committed=None):
        from gpu_orientation_contract import RecoverGpu,SwitchGPU,PROFILES,recoverable_acquire
        from active_session import discovery
        from windows_monitor_module import BoundDisplaySource
        from synthetic_host import record,VIDEO,HEARTBEAT
        from contextlib import ExitStack
        with ExitStack() as scope:
            if not self.one_shot.armed() or not allowed() or tls.getpeername()[0]!='127.0.0.1' or expected is None:
                return None
            actual=discovery() if verification is None else verification()
            if (actual is None or not getattr(actual,'mode',None) or
                actual.target!=expected.target or actual.mode!=expected.mode or actual.mode[:2]!=PROFILES[axis][0]):
                return None
            class GeometryOnly:
                def __init__(self,b):self.geometry=b.geometry
                def close(self):pass
            if verification is None:
                lease=scope.enter_context(BoundDisplaySource(actual.target,actual.geometry,GeometryOnly,
                                  user_confirmed=True,allow_amyuni=True,duration=None if duration is None else duration+5))
                if getattr(expected,"source",lease.binding.source)!=lease.binding.source:
                    return None
                from traced_exact_proof import valid
                check_display=lambda:valid(lease.binding,actual)
            else:
                check_display=lambda:verification()==actual
            accepted=Accepted(attempt,tls,actual.target,actual.mode[:2])
            deadline=float("inf") if duration is None else monotonic()+duration
            def prove(permit):
                return (permit is accepted and allowed() and monotonic()<deadline and
                        permit.tls is tls and permit.attempt is attempt and check_display())
            def make_job(permit):
                return self.spawn(permit,actual.mode)
            attempted_video=False
            send_in_progress=False
            def fallback_clean():
                if attempted_video or not prove(accepted) or tls.getpeername()[0]!='127.0.0.1' or tls.fileno()<0:
                    return False
                notify("gpu_unavailable","clean_local_initialization_failure")
                return True
            count=0
            keys=0
            start=monotonic()
            window_start=start
            window_n=0
            sends=[]
            gaps=[]
            last=None
            def timing(finish=False):
                nonlocal window_n,window_start
                elapsed=monotonic()-window_start
                if not window_n or (not finish and elapsed<10):return
                for name,values in [('queue',bridge.queue_ms),('wait',bridge.wait_ms),('send',sends)]:
                    if values:
                        v=sorted(values)
                        notify(name+'_ms_p50_p95',(round(v[len(v)//2],3),round(v[math.ceil(.95*len(v))-1],3)))
                        values.clear()
                order=sorted(gaps)
                p50=order[len(order)//2] if order else 0.0
                p95=order[math.ceil(.95*len(order))-1] if order else 0.0
                notify("canary_video_timing",f"frames={window_n} fps={(len(gaps)/sum(gaps)*1000 if gaps and sum(gaps)>0 else 0):.2f} gap_p50/p95={p50:.2f}/{p95:.2f} total={count} idrs={keys}")
                window_start=monotonic();window_n=0;gaps.clear()
            def emit(key,packet):
                nonlocal count,keys,last,window_n,window_start,attempted_video,send_in_progress
                sent_start=monotonic()
                if count==0 and switch_deadline is not None and sent_start>=switch_deadline:
                    raise PermissionError("gpu_switch_deadline")
                wire=record(VIDEO,bytes((int(key),))+packet)
                attempted_video=True
                send_in_progress=True
                tls.sendall(wire)
                send_in_progress=False
                sends.append(1000*(monotonic()-sent_start))
                now=monotonic()
                if last is not None:gaps.append((now-last)*1000)
                last=now
                count+=1;keys+=int(key);window_n+=1
                if count==1:
                    window_start=now
                    notify("canary_first_idr","sps_pps_verified")
                    if first_committed is not None:first_committed()
                timing()
            try:
                if not self.one_shot.claim(accepted,lambda:prove(accepted)):return None
                if not prove(accepted):raise PermissionError("Exact reset target refused")
                out,command,end,budget,lock,progress=make_job(accepted)
                try:bridge=ResetPipe(out,command,end,lambda:prove(accepted),emit,progress=progress,soft_grace=1.4,accept_pts=accept_pts)
                except BaseException:end();raise
            except (OSError,ValueError,EOFError) as exc:
                if isinstance(exc,LocalStartupFailure) and fallback_clean():return None
                notify("canary_end_reason","job_startup_error")
                notify("gpu_closed","no_automatic_fallback")
                raise CanaryEnded("Monitor canary could not start; next connection returns to GDI") from exc
            if bridge is None:return None  # unchanged GDI on next accepted connection
            scope.callback(bridge.close)
            scope.callback(timing, True)
            try:
                notify('capture_backend','wgc_gpu_job')
                tls.settimeout(.75)
                warm=min(monotonic()+self.startup_budget,deadline,switch_deadline or float("inf"))
                while bridge.q.empty():
                    if not prove(accepted):raise PermissionError("exact_target_revoked")
                    now=monotonic()
                    with lock:
                        expired=budget.expired(now)
                        stage=budget.stage
                    if getattr(progress,"boot_failure",None) is not None:
                        notify("gpu_boot_failure",progress.boot_failure)
                        raise LocalStartupTimeout("GPU child rejected startup")
                    if now>=warm or expired:
                        notify("startup_phase_timeout",stage)
                        raise LocalStartupTimeout("Canary startup timed out")
                    # Do not contend with child startup. No video is sent here;
                    # ResetGate still proves the exact target before any commit.
                    sleep(.030)
                last_keepalive=monotonic()
                while prove(accepted):
                    mode, request_idr=control()
                    if mode not in (None,axis):raise SwitchGPU(mode,count)
                    def coalesce():
                        mode,key=control()
                        if mode not in (None,axis):raise SwitchGPU(mode,count)
                        return key
                    before=len(bridge.reset_durations)
                    outcome=bridge.deliver(force_key=(count==0 or request_idr),once_waiting=coalesce)
                    if outcome=="video":last_keepalive=monotonic()
                    elif outcome=="idle" and monotonic()-last_keepalive>=1.0:
                        if not prove(accepted):raise PermissionError("Heartbeat exact target revoked")
                        tls.sendall(record(HEARTBEAT,b""))
                        last_keepalive=monotonic()
                        pass  # heartbeat still written; avoid logging once per second forever
                    if len(bridge.reset_durations)>before:
                        notify("canary_refresh_idr",f"ms={1000*bridge.reset_durations[-1]:.1f} discarded={bridge.discards}")
                if monotonic()<deadline:raise PermissionError("Authenticated exact target revoked")
                return count
            except (ValueError,EOFError,OSError) as exc:
                if isinstance(exc,LocalStartupTimeout):
                    bridge.close()
                    if fallback_clean():return None
                from pilot_stage_forensics import classify
                reason="child_liveness_missing_hard" if str(exc)=="v2 child liveness missing hard" else str(exc) if str(exc) in ("exact_target_revoked","decoder_refresh_timed_out","wrong_epoch_sequence","missing_full_decoder_refresh","expired_epoch_packet") else classify(exc)
                if monotonic()>=deadline and (str(exc)=="exact_target_revoked" or reason in ("target_or_epoch_revoked","target_revoked_before_tls","timeout_unspecified")):
                    notify("canary_end_reason","pilot_deadline")
                    return count
                stages=progress.snapshot()
                notify("canary_child_stages",stages)
                if recoverable_acquire(reason,count,send_in_progress,stages,
                    lambda:tls.getpeername()[0]=="127.0.0.1" and tls.fileno()>=0 and prove(accepted)):
                    # Outbound framed writes are synchronous; exception originates in
                    # the private pipe. Reap this Job before the next epoch.
                    bridge.close()
                    raise RecoverGpu(count) from exc
                notify("canary_end_reason",reason)
                notify('gpu_closed','no_automatic_fallback')
                raise CanaryEnded("Monitor canary ended; next connection returns to GDI") from exc

def start_job(accepted, mode):
    """Only isolated host calls this after live AUTH/START. Child gets no TLS/ADB."""
    if tuple(mode[:2])!=accepted.geometry or accepted.geometry not in ((1920,1200),(1200,1920)):raise PermissionError("Landscape only")
    k=c.WinDLL('kernel32',use_last_error=True)
    k.CreateJobObjectW.argtypes=(c.c_void_p,w.LPCWSTR);k.CreateJobObjectW.restype=w.HANDLE
    k.SetInformationJobObject.argtypes=(w.HANDLE,c.c_int,c.c_void_p,w.DWORD)
    k.AssignProcessToJobObject.argtypes=(w.HANDLE,w.HANDLE)
    k.CloseHandle.argtypes=(w.HANDLE,)
    budget=BootBudget(monotonic())
    lock=threading.Lock()
    job=k.CreateJobObjectW(None,None)
    if not job:raise c.WinError(c.get_last_error())
    done=False
    proc=None
    def close():
        nonlocal done
        if done:return
        done=True
        k.CloseHandle(job)
        if proc:
            with suppress(OSError):proc.stdin.close()
            if proc.poll() is None:
                try:proc.wait(1)
                except subprocess.TimeoutExpired:
                    proc.kill();proc.wait(1)
            with suppress(OSError):proc.stdout.close()
    try:
        limits=Extended();limits.BasicLimitInformation.LimitFlags=0x2000
        if not k.SetInformationJobObject(job,9,c.byref(limits),c.sizeof(limits)):raise c.WinError(c.get_last_error())
        path=Path(__file__).with_name('usb_gpu_job_child.py')
        proc=subprocess.Popen([sys.executable,'-B',str(path)],stdin=subprocess.PIPE,
                    stdout=subprocess.PIPE,stderr=subprocess.PIPE,close_fds=True,creationflags=subprocess.CREATE_NO_WINDOW|subprocess.BELOW_NORMAL_PRIORITY_CLASS)
        if not k.AssignProcessToJobObject(job,w.HANDLE(int(proc._handle))):raise c.WinError(c.get_last_error())
        body=json.dumps([accepted.target,mode],separators=(',',':'),ensure_ascii=True).encode('ascii')
        if len(body)>256:raise ValueError('Invalid pilot contract')
        proc.stdin.write(body+b'\n');proc.stdin.flush()
        progress=Progress(lambda:proc.poll() is None)
        def flags():
            while True:
                line=proc.stderr.readline(256)
                if not line:return
                if not line.endswith(b"\n"):continue
                if line.startswith(b"WGC_PROGRESS "):
                    progress.observe(line);continue
                if line.startswith(b"WGC_BOOT_FAIL "):
                    failure=line[14:].strip().decode("ascii",errors="ignore")
                    if failure in ("PermissionError","OSError","ValueError","ImportError","RuntimeError"):
                        progress.boot_failure=failure
                    continue
                prefix=b"WGC_BOOT "
                if line.startswith(prefix):
                    code=line[len(prefix):].strip().decode("ascii",errors="ignore")
                    with lock:
                        if budget.observe(code,monotonic()):
                            print("PROBE boot_phase",budget.stage,round(1000*(monotonic()-budget.born),1),flush=True)
                elif line.startswith(b"WGC_STAGE "):
                    # Owned child emits only static names and numeric elapsed timings.
                    if all(x in b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_ =.\r\n-" for x in line):
                        print(line.decode("ascii").rstrip(),flush=True)
        threading.Thread(target=flags,daemon=True).start()
        return proc.stdout,proc.stdin,close,budget,lock,progress
    except (OSError,ValueError) as exc:
        close()
        if isinstance(exc,PermissionError):raise
        raise LocalStartupFailure("Local Windows Job startup failed cleanly") from exc
    except BaseException:
        close()
        raise
