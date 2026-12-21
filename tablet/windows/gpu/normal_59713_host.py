"""Dysland Windows USB Monitor entry point. No LAN and no input replay."""
import argparse, hashlib, ipaddress, json, re, socket, ssl, subprocess, tempfile, time
from contextlib import contextmanager
from pathlib import Path

from frame_unavailable import NoFreshFrame
from active_session import discovery, open_capture, UsbLiveSession, USB_FPS
from display_provider import SyntheticProvider
from monitor_pair_v2 import PairAttempt
from synthetic_host import HELLO, HEARTBEAT, START, START_1823, ERROR, read_record, record
from usb_monitor_host import AUTH,AUTHENTICATED

LOCAL_PORT=59713
OPENSSL=None
ADB=None  # resolved from the existing per-user setup before offers

def quiet_run(argv, **kwargs):
    # A console child started by pythonw otherwise creates a visible window.
    return subprocess.run(argv, creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0), **kwargs)

def exact_device(adb):
    # ADB -d selects exactly one USB transport, rejects multiple and excludes TCP/emulators.
    proc=quiet_run([str(adb),"-d","get-serialno"],capture_output=True,text=True,timeout=8,check=True)
    serial=proc.stdout.strip()
    if not re.fullmatch(r"[A-Za-z0-9_-]{4,64}",serial):
        raise PermissionError("Nenhum Galaxy USB único foi autorizado")
    cmd=[str(adb),"-s",serial]
    if quiet_run(cmd+["get-state"],capture_output=True,text=True,timeout=8,check=True).stdout.strip()!="device":
        raise PermissionError("Autorize a depuração USB no Galaxy")
    return cmd

def reverse_rows(cmd):
    result=quiet_run(cmd+["reverse","--list"],capture_output=True,text=True,timeout=8,check=True)
    return [line.split()[-2:] for line in result.stdout.splitlines()]

@contextmanager
def reverse(adb, port, expected_serial=None):
    cmd=exact_device(adb)
    if expected_serial is not None and cmd[-1]!=expected_serial:
        raise PermissionError("O Galaxy USB conectado não é o tablet inscrito")
    loc=f"tcp:{LOCAL_PORT}"
    remote=f"tcp:{port}"
    marker=Path(__file__).resolve().parents[1]/"usb-settings"/"owned_reverse.json" if expected_serial else None
    if marker and marker.is_file():
        prior=json.loads(marker.read_text(encoding="utf-8"))
        old=prior.get("port")
        if prior.get("serial")==expected_serial and type(old) is int and 1024<=old<=65535 and [loc,f"tcp:{old}"] in reverse_rows(cmd):
            # A successful exclusive bind proves the old listener is gone without connecting to it.
            with socket.socket(socket.AF_INET,socket.SOCK_STREAM) as check:
                check.setsockopt(socket.SOL_SOCKET,socket.SO_EXCLUSIVEADDRUSE,1)
                check.bind(("127.0.0.1",old))
                quiet_run(cmd+["reverse","--remove",loc],capture_output=True,timeout=8,check=True)
    quiet_run(cmd+["reverse","--no-rebind",loc,remote],capture_output=True,timeout=8,check=True)
    try:
        if marker:
            tmp=marker.with_suffix(".tmp")
            tmp.write_text(json.dumps({"serial":expected_serial,"port":port}),encoding="utf-8")
            tmp.replace(marker)
        yield cmd
    finally:
        try:
            if [loc,remote] in reverse_rows(cmd):
                quiet_run(cmd+["reverse","--remove",loc],capture_output=True,timeout=8,check=True)
            if marker: marker.unlink(missing_ok=True)
        except (OSError,subprocess.SubprocessError):
            # Retain the marker so only our own proven orphan can be cleaned next time.
            pass

@contextmanager
def tls_identity(openssl):
    with tempfile.TemporaryDirectory(prefix="dysland-usb-") as work:
        key,cert=Path(work)/"tls.key",Path(work)/"tls.pem"
        quiet_run([str(openssl),"req","-x509","-newkey","rsa:2048","-nodes","-sha256",
                        "-subj","/CN=Dysland USB Monitor","-days","1","-keyout",str(key),"-out",str(cert)],
                       stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,timeout=10,check=True)
        pin=hashlib.sha256(ssl.PEM_cert_to_DER_cert(cert.read_text(encoding="ascii"))).hexdigest()
        ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.minimum_version=ssl.TLSVersion.TLSv1_2
        ctx.load_cert_chain(str(cert),str(key))
    yield ctx,pin

@contextmanager
def pattern():
    class Pattern(SyntheticProvider):
        def still_valid(self): return True
    yield Pattern()

def unlocked():
    import ctypes as c
    from ctypes import wintypes as w
    u=c.WinDLL("user32")
    u.OpenInputDesktop.argtypes=(w.DWORD,w.BOOL,w.DWORD)
    u.OpenInputDesktop.restype=w.HANDLE
    u.CloseDesktop.argtypes=(w.HANDLE,)
    u.GetUserObjectInformationW.argtypes=(w.HANDLE,c.c_int,c.c_void_p,w.DWORD,c.POINTER(w.DWORD))
    h=u.OpenInputDesktop(0,False,1)
    if not h:return False
    try:
        name=c.create_unicode_buffer(128); size=w.DWORD()
        return bool(u.GetUserObjectInformationW(h,2,name,c.sizeof(name),c.byref(size)) and name.value.casefold()=="default")
    finally:
        u.CloseDesktop(h)

ORIENTATION=18

class TimingWindow:
    """Minimized per-window timing only; never logs image or peer metadata."""
    def __init__(self,clock,notify):
        self.clock,self.notify=clock,notify
        self.start=clock()
        self.count=0
        self.samples={}
    def add(self,metric,seconds):
        values=self.samples.setdefault(metric,[])
        if len(values)<512:values.append(seconds*1000)
    def emit(self,final=False):
        elapsed=self.clock()-self.start
        if not self.count or (elapsed<10 and not final):return
        parts=[f"frames={self.count}",f"fps={self.count/max(elapsed,.001):.1f}"]
        for name,values in sorted(self.samples.items()):
            sorted_ms=sorted(values)
            mid=sorted_ms[len(sorted_ms)//2]
            tail=sorted_ms[int((len(sorted_ms)-1)*.95)]
            parts.append(f"{name}_p50/p95={mid:.1f}/{tail:.1f}")
        self.notify("stream_timing"," ".join(parts))
        self.count=0
        self.samples.clear()
        self.start=self.clock()

def negotiated_landscape(request, target, rotation, offered, fresh_discovery, allowed):
    # Called only after the normal authenticated START and OrientationSession.rotate.
    if request not in (0,1) or target is None or rotation is None or not allowed():
        return False
    if target.target != offered.target or target.mode[:2] != ((1200,1920) if request else (1920,1200)):
        return False
    if not rotation.stable():  # QDC + DEVMODE + exact identities/topology
        return False
    fresh=fresh_discovery()
    return bool(fresh and (fresh.target,fresh.mode)==(target.target,target.mode))

def stream(tls, attempt, identity, factory, duration, clock=time.monotonic,
           allowed=lambda:True, notify=lambda *_:None, orientation_factory=None, owned_factory=None, overlap_offer=None, stable_capture=False, isolated_pilot=None):
    from synthetic_host import REQUEST_KEY
    from contextlib import ExitStack
    from adaptive_orientation import RotationRefused
    import msvcrt,sys,select

    if tls.getpeername()[0]!="127.0.0.1":raise PermissionError("Somente loopback USB")
    tls.settimeout(5)
    nonce=attempt.challenge()
    label=b"Dysland Monitor USB;rotate-v1" if orientation_factory else b"Dysland Monitor USB"
    tls.sendall(record(HELLO,b"2\n"+identity.hex().encode()+b"\n"+label+b"\n"+nonce.hex().encode()))
    if not attempt.verify(read_record(tls,{AUTH:(32,32)})[1]):raise PermissionError("Código USB recusado")
    tls.sendall(record(AUTHENTICATED,b"\1"))
    if read_record(tls,{START:(3,3)})[1]!=START_1823:raise PermissionError("O Monitor USB é somente leitura")
    if not allowed():raise PermissionError("Windows bloqueado; transmissão não iniciada")
    rotation=orientation_factory() if orientation_factory else None
    commands={REQUEST_KEY:(0,0),ORIENTATION:(1,1)} if rotation else {REQUEST_KEY:(0,0)}
    deadline=float("inf") if duration is None else clock()+duration
    frames=0; clean=False
    interactive=bool(sys.stdin and sys.stdin.isatty())
    nearest=lambda dt: bool(tls.pending() or select.select([tls],[],[],dt)[0])
    target=None
    performance=None
    try:
        with ExitStack() as session_scope:
            def acquire():
                selected = overlap_offer if target is None else target
                open_source = factory if target is None else lambda: owned_factory(target)
                from active_session import native_dxgi
                if stable_capture or (overlap_offer is not None and native_dxgi(selected.mode)):
                    from latest_capture import LatestCapture
                    # GDI resources stay on the capture thread, MF stays here. Only an
                    # owned immutable newest frame crosses between the two.
                    src=session_scope.enter_context(LatestCapture(open_source,allowed,deadline,clock,
                                                                  fresh_limit=.150 if stable_capture else None))
                else:
                    src=session_scope.enter_context(open_source())
                return src,(UsbLiveSession(src,session_scope,stable=True) if stable_capture else UsbLiveSession(src,session_scope))
            force_key=True
            def session_valid(src):
                verifier=getattr(src,"still_valid_with_orientation",None)
                if rotation is not None and verifier is not None and callable(getattr(rotation,"stable_binding",None)):
                    rotation.last_binding_reason=None
                    result=verifier(rotation)
                    if not result:
                        r=rotation.last_binding_reason
                        notify("orientation_proof_rejected", r.value if r is not None else "source_closed_or_expired")
                    return result
                return src.still_valid() and (rotation is None or rotation.stable())
            def control(dt):
                nonlocal force_key
                if not nearest(dt):return None
                kind,payload=read_record(tls,commands)
                if kind==REQUEST_KEY:
                    force_key=True
                    return None
                mode=payload[0]
                if mode not in (0,1):raise ValueError("Orientação inválida")
                return mode
            # Give negotiating clients time to choose an orientation before first pixels.
            first=control(.30) if rotation else None
            last_mode=first
            if isolated_pilot is not None and stable_capture and overlap_offer is not None and first not in (0,1):
                notify("gpu_unavailable","portrait_not_supported" if first==1 else "landscape_request_required")
                return 0
            if first is not None:
                try:
                    target=rotation.rotate(first)
                    notify("orientation","portrait" if first else "landscape")
                except RotationRefused:
                    notify("orientation_rejected","last_virtual_mode_unchanged")
            def change_mode(new_mode):
                nonlocal target, last_mode, force_key
                session_scope.close()
                last_mode=new_mode
                try:
                    target=rotation.rotate(new_mode)
                    notify("orientation","portrait" if new_mode else "landscape")
                except RotationRefused:
                    notify("orientation_rejected","last_virtual_mode_unchanged")
                force_key=True
                return acquire()
            if isolated_pilot is not None and stable_capture and overlap_offer is not None:
                if not negotiated_landscape(first,target,rotation,overlap_offer,discovery,allowed):
                    notify("gpu_unavailable","portrait_not_supported" if first==1 else "landscape_proof_required")
                    return 0
                def canary_control():
                    nonlocal force_key
                    mode=control(0)
                    want=force_key
                    force_key=False
                    return mode,want
                from gpu_orientation_contract import run_gpu_epochs
                def run_epoch(current,axis,switch_deadline,accept_pts,first_committed):
                    value=isolated_pilot.after_auth(tls=tls,attempt=attempt,expected=current,
                        allowed=allowed,control=canary_control,duration=duration,notify=notify,
                        axis=axis,switch_deadline=switch_deadline,accept_pts=accept_pts,
                        first_committed=first_committed)
                    if value is None:raise PermissionError("GPU startup refused")
                    return value
                piloted=run_gpu_epochs(initial=target,axis=first,run_epoch=run_epoch,
                    rotate=rotation.rotate,refused=RotationRefused,
                    validate=lambda a,t:negotiated_landscape(a,t,rotation,overlap_offer,discovery,allowed),
                    allowed=allowed,notify=notify)
                if piloted is not None:
                    clean=allowed()
                    return piloted
                notify("gpu_unavailable","startup_or_target_not_ready")
                return 0
            source,session=acquire()
            if stable_capture: notify("capture_backend","gdi_media_foundation_pipeline")
            notify("accepted")
            last_payload=clock()
            stream_start=last_payload
            last_frame_sent=None
            performance=TimingWindow(time.perf_counter,notify)
            # One synchronous send at a time, with bounded transport backpressure.
            tls.setsockopt(socket.IPPROTO_TCP,socket.TCP_NODELAY,1)
            tls.setsockopt(socket.SOL_SOCKET,socket.SO_SNDBUF,65536)
            tls.settimeout(.75)
            while clock()<deadline:
                start=clock()
                verify_start=time.perf_counter()
                if interactive and msvcrt.kbhit() and msvcrt.getwch().casefold()=="q":break
                if not allowed():break
                if overlap_offer is not None:
                    early_mode=control(0)
                    if early_mode is not None and early_mode!=last_mode:
                        source,session=change_mode(early_mode)
                        continue
                if not session_valid(source):
                    notify("session_ended","virtual_display_changed")
                    raise PermissionError("Monitor virtual desligado, clonado ou modo alterado")
                performance.add("proof_pre_ms",time.perf_counter()-verify_start)
                try:
                    raw=session.video_record(force_key=force_key,metrics=performance.add)
                    force_key=False
                except NoFreshFrame:
                    raw=None
                    performance.add("no_frame_attempt_ms",time.perf_counter()-verify_start)
                except PermissionError:
                    notify("session_ended","frame_guard_rejected")
                    raise
                if raw is None and not frames and clock()-stream_start>5:
                    raise OSError("DXGI did not supply the initial frame")
                if raw is None and clock()-last_payload>=2 and allowed() and session_valid(source):
                    tls.sendall(record(HEARTBEAT,b""))
                    last_payload=clock()
                if raw is not None:
                    if overlap_offer is not None:
                        early_mode=control(0)
                        if early_mode is not None and early_mode!=last_mode:
                            # No dependent packet from this abandoned encoder can be sent.
                            source,session=change_mode(early_mode)
                            continue
                    verify_start=time.perf_counter()
                    if clock()>=deadline or not allowed():break
                    if not session_valid(source):
                        notify("session_ended","virtual_display_changed")
                        raise PermissionError("O alvo virtual mudou durante a captura")
                    sent_start=time.perf_counter()
                    performance.add("proof_post_ms",sent_start-verify_start)
                    tls.sendall(raw);frames+=1
                    last_payload=clock()
                    sent_at=time.perf_counter()
                    if last_frame_sent is not None:
                        performance.add("frame_interval_ms",sent_at-last_frame_sent)
                    last_frame_sent=sent_at
                    performance.add("send_ms",sent_at-sent_start)
                    performance.count+=1
                    performance.emit()
                new_mode=control(0 if overlap_offer is not None and hasattr(source,'worker') else max(0,1/USB_FPS-(clock()-start)))
                if new_mode is not None and new_mode!=last_mode:
                    source,session=change_mode(new_mode)
            clean=allowed()
            tls.sendall(record(ERROR,b"Dysland USB session ended"))
    except (EOFError,ConnectionResetError,ConnectionAbortedError,BrokenPipeError,ssl.SSLEOFError):
        clean=allowed()
        raise
    finally:
        if performance is not None:performance.emit(final=True)
        if rotation and clean and rotation.restore():
            notify("orientation","restored")
    return frames

def handoff(cmd, identity, pin, code, background=False):
    target=None
    for package_id in ("com.bourim.dysland.usb", "com.bourim.lumapad"):
        installed=quiet_run(cmd+["shell","dumpsys","package",package_id],
                                 capture_output=True,text=True,timeout=10,check=False)
        match=re.search(r"\bversionCode=(\d+)\b",installed.stdout)
        if match and int(match[1])>=28:
            target=package_id
            break
    if target is None:
        raise OSError("O Galaxy precisa do Dysland USB 0.5.4 com Monitor integrado. Nenhuma captura foi aberta.")
    offer = ["--es","usb_port",str(LOCAL_PORT),"--es","usb_id",identity.hex(),
             "--es","usb_fingerprint",pin,"--es","usb_code",code.hex()]
    if background:
        r=quiet_run(cmd+["shell","am","broadcast","-a","com.bourim.lumapad.action.OFFER_USB",
                              "-n",target+"/com.bourim.lumapad.UsbMonitorOfferReceiver",*offer],
                         capture_output=True,text=True,timeout=15)
        if r.returncode or not re.search(r"Broadcast completed:\s*result=28\b",r.stdout):
            raise OSError("A versão no Galaxy não confirma a oferta passiva da Ilha")
        return target
    r=quiet_run(cmd+["shell","am","start","-W","-a","com.bourim.lumapad.action.PAIR_USB",
                          "-n",target+"/com.bourim.lumapad.MainActivity",*offer],
                     capture_output=True,text=True,timeout=15)
    if r.returncode or "Status: ok" not in r.stdout:
        raise OSError("Não foi possível abrir o Monitor integrado. Confirme a versão 0.5.4 do Dysland no Galaxy.")
    print("No Galaxy, confirme Conectar na tela Monitor do Dysland. A oferta fica ativa enquanto este atalho estiver aberto e o Galaxy estiver no USB.",flush=True)

def run_usb(*, synthetic=False, approved=False, duration=None, adb=ADB, openssl=OPENSSL, open_app=False, notify=lambda *_:None, stop_file=None, background=False, expected_serial=None, isolated_pilot=None):
    if background and (synthetic or not open_app or not expected_serial):
        raise PermissionError("A oferta passiva exige Galaxy USB inscrito e o app integrado")
    def stop_requested():return bool(stop_file and stop_file.exists())
    if synthetic and duration is None: duration=45
    if duration is not None and not 5<=duration<=(55 if synthetic else 295):
        raise ValueError("Duração fora do limite do modo escolhido")
    offer=None
    if not synthetic:
        if not approved:
            raise PermissionError("Confirme explicitamente que deseja transmitir apenas a tela virtual Amyuni")
        offer=discovery()
        if offer is None:
            raise PermissionError("Não há saída virtual Amyuni assinada, ativa e independente")
    import secrets
    with tls_identity(openssl) as (ctx,pin),socket.socket(socket.AF_INET,socket.SOCK_STREAM) as server:
        server.bind(("127.0.0.1",0));server.listen(1);server.settimeout(1)
        with reverse(adb,server.getsockname()[1],expected_serial) as cmd:
            identity=secrets.token_bytes(16);attempt=PairAttempt(identity,lifetime=90 if background else 120 if synthetic else None)
            _,code=attempt.local_offer()
            target=None
            try:
                if open_app:
                    target=handoff(cmd,identity,pin,code,background)
                else:
                    print(json.dumps(dict(host="127.0.0.1",port=LOCAL_PORT,host_id=identity.hex(),
                                          fingerprint=pin,usb_code=code.hex(),captures="pattern" if synthetic else "virtual-only"),ensure_ascii=False),flush=True)
                notify("waiting")
                import msvcrt,sys
                until=time.monotonic()+(89 if background else 118) if (background or synthetic) else float("inf")
                next_offer=time.monotonic()+25
                next_check=0
                absent_checks=0
                while True:
                    if stop_requested() or (sys.stdin and sys.stdin.isatty() and msvcrt.kbhit() and msvcrt.getwch().casefold()=="q"):
                        notify("stopped");return
                    now=time.monotonic()
                    if now>=until:
                        if background:return
                        raise TimeoutError("Oferta de diagnóstico encerrada")
                    if background and now>=next_offer and until-now>7:
                        try:
                            target=handoff(cmd,identity,pin,code,True)
                        except (subprocess.SubprocessError,OSError):
                            # Never replace an already delivered token merely because
                            # an ADB refresh was busy. The existing listener stays ready.
                            next_offer=time.monotonic()+3
                        else:
                            next_offer=time.monotonic()+25
                    if not synthetic and not unlocked():raise PermissionError("Windows bloqueado; oferta encerrada")
                    if now>=next_check:
                        try:
                            state=quiet_run(cmd+["get-state"],capture_output=True,text=True,timeout=6,check=False)
                        except subprocess.TimeoutExpired:
                            # A busy ADB daemon is not a disconnect. The tunnel itself remains authoritative.
                            next_check=time.monotonic()+4
                        else:
                            if state.returncode==0 and state.stdout.strip()=="device":
                                absent_checks=0
                            else:
                                absent_checks+=1
                                if absent_checks>=2:
                                    raise ConnectionError("Galaxy desconectado")
                            next_check=time.monotonic()+3
                    try:
                        conn,addr=server.accept()
                        break
                    except socket.timeout:
                        continue
                with conn:
                    if not ipaddress.ip_address(addr[0]).is_loopback:
                        raise PermissionError("Loopback apenas")
                    conn.settimeout(5)
                    with ctx.wrap_socket(conn,server_side=True) as tls:
                        stable_capture=background and not synthetic
                        factory=pattern if synthetic else lambda:open_capture(offer,confirmation=True,duration=None if duration is None else duration+5,stable=stable_capture)
                        if not synthetic:
                            print("Para encerrar a transmissão no PC, pressione Q. Fechar o Monitor no Galaxy também encerra.",flush=True)
                        from adaptive_orientation import OrientationSession
                        def oriented_capture(row):
                            current=discovery()
                            if not current or current.target!=row.target or current.mode!=row.mode:
                                raise PermissionError("O modo virtual não foi confirmado para captura")
                            return open_capture(current,confirmation=True,duration=None if duration is None else duration+5,stable=stable_capture)
                        try:
                            sent=stream(tls,attempt,identity,factory,duration,
                                        allowed=lambda:not stop_requested() and (synthetic or unlocked()),notify=notify,
                                        orientation_factory=None if synthetic else lambda:OrientationSession(
                                            offer.target,allowed=unlocked),owned_factory=oriented_capture,
                                        overlap_offer=None if synthetic else offer,stable_capture=stable_capture,isolated_pilot=None if synthetic else isolated_pilot)
                        except (EOFError,ConnectionResetError,ConnectionAbortedError,BrokenPipeError):
                            notify("stopped","peer_closed")
                            return
                        notify("stopped")
                        print(json.dumps(dict(frames_sent=sent, input_events=0)),flush=True)
            finally:
                attempt.cancel()
                if background and target:
                    try:
                        quiet_run(cmd+["shell","am","broadcast","-a","com.bourim.lumapad.action.CLEAR_USB",
                                             "-n",target+"/com.bourim.lumapad.UsbMonitorOfferReceiver",
                                             "--es","usb_id",identity.hex()],
                                       capture_output=True,timeout=4)
                    except (OSError,subprocess.SubprocessError):
                        pass
