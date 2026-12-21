"""Dysland Tablet keyboard and touchpad. Separate USB lease; no monitor dependency."""
from contextlib import contextmanager
from pathlib import Path
import ipaddress,json,re,secrets,socket,ssl,subprocess,time

from normal_59713_host import ADB,OPENSSL,exact_device,reverse_rows,quiet_run,tls_identity,unlocked
from dysland_input_wire import Framer,Limiter,Offer,ProtocolError,event
from dysland_windows_input import DesktopInput

PORT=59714
PACKAGE='com.bourim.dysland.usb'
RECEIVER=PACKAGE+'/com.bourim.lumapad.UsbInputOfferReceiver'
A_OFFER='com.bourim.lumapad.action.OFFER_INPUT_USB'
A_CLEAR='com.bourim.lumapad.action.CLEAR_INPUT_USB'
READY=b'{"v":1,"ok":true}\n'
IO_TIMEOUT=.55
IDLE_SECONDS=6

@contextmanager
def input_tunnel(pc_port,serial,settings):
    cmd=exact_device(ADB)
    if cmd[-1]!=serial:raise PermissionError('unpaired USB')
    loc,remote=f'tcp:{PORT}',f'tcp:{pc_port}'
    marker=settings/'owned_input_reverse.json'
    if marker.is_file():
        try: prior=json.loads(marker.read_text(encoding='utf-8'))
        except (OSError,ValueError): prior={}
        old=prior.get('port')
        if prior.get('serial')==serial and type(old) is int and 1024<=old<=65535 and [loc,f'tcp:{old}'] in reverse_rows(cmd):
            with socket.socket() as check:
                check.setsockopt(socket.SOL_SOCKET,socket.SO_EXCLUSIVEADDRUSE,1)
                check.bind(('127.0.0.1',old))
                quiet_run(cmd+['reverse','--remove',loc],capture_output=True,timeout=8,check=True)
    quiet_run(cmd+['reverse','--no-rebind',loc,remote],capture_output=True,timeout=8,check=True)
    try:
        tmp=marker.with_suffix('.tmp')
        tmp.write_text(json.dumps({'serial':serial,'port':pc_port}),encoding='utf-8')
        tmp.replace(marker)
        yield cmd
    finally:
        try:
            if [loc,remote] in reverse_rows(cmd):
                quiet_run(cmd+['reverse','--remove',loc],capture_output=True,timeout=8,check=True)
            marker.unlink(missing_ok=True)
        except (OSError,subprocess.SubprocessError):
            pass

def broadcast(cmd,action,identity,pin=None,token=None):
    args=['--es','usb_id',identity]
    if action==A_OFFER:
        args+=['--es','usb_port',str(PORT),'--es','usb_fingerprint',pin,'--es','usb_code',token]
    result=quiet_run(cmd+['shell','am','broadcast','-a',action,'-n',RECEIVER,*args],
                     capture_output=True,text=True,timeout=12,check=False)
    return result.returncode==0 and bool(re.search(r'Broadcast completed:\s*result=29\b',result.stdout))

def serve_input(sock,framer,allowed,dispatch,*,clock=time.monotonic):
    last=clock()
    limit=Limiter(clock=clock)
    sock.settimeout(IO_TIMEOUT)
    while allowed():
        try: raw=framer.next()
        except socket.timeout:
            if clock()-last>=IDLE_SECONDS:return 'idle'
            continue
        except EOFError:return 'closed'
        if not allowed():return 'blocked'
        ev=event(raw)
        weight=4 if ev[0]=='text' else 3 if ev[0]=='click' else 1
        if not limit.allow(weight):
            if ev[0] in ('move','scroll','ping'):continue
            raise ProtocolError('rate limit')
        last=clock()
        if ev[0]=='bye':return 'closed'
        if ev[0]!='ping':dispatch(ev)
    return 'blocked'

def authenticate_transport(tls,attempt,allowed,*,clock=time.monotonic):
    framer=Framer(tls)
    until=clock()+3
    tls.settimeout(IO_TIMEOUT)
    while allowed() and clock()<until:
        try: raw=framer.next()
        except socket.timeout:continue
        except EOFError:return None
        if attempt.authenticate(raw) and allowed():
            tls.sendall(READY)
            return framer
        return None
    return None

def serve_offer(serial,settings,allowed,report):
    with tls_identity(OPENSSL) as (context,pin),socket.socket() as server:
        server.bind(('127.0.0.1',0))
        server.listen(1)
        server.settimeout(.60)
        with input_tunnel(server.getsockname()[1],serial,settings) as cmd:
            if not allowed():return
            # Stable only for this one-use offer; never reused after any session.
            identity,token=secrets.token_hex(16),secrets.token_hex(32)
            attempt=Offer(identity,token)
            if not broadcast(cmd,A_OFFER,identity,pin,token):
                raise OSError('keyboard receiver unavailable')
            report('input_waiting')
            refresh=time.monotonic()+24
            rejected=0
            try:
                while allowed() and not attempt.expired():
                    if time.monotonic()>=refresh:
                        try:
                            ok=broadcast(cmd,A_OFFER,identity,pin,token)
                            refresh=time.monotonic()+(24 if ok else 4)
                        except (OSError,subprocess.SubprocessError):
                            refresh=time.monotonic()+4
                    try:conn,peer=server.accept()
                    except socket.timeout:continue
                    with conn:
                        if not ipaddress.ip_address(peer[0]).is_loopback:continue
                        conn.setsockopt(socket.IPPROTO_TCP,socket.TCP_NODELAY,1)
                        conn.settimeout(3)
                        try:
                            with context.wrap_socket(conn,server_side=True) as tls:
                                try:framer=authenticate_transport(tls,attempt,allowed)
                                except ProtocolError:framer=None
                                if not framer:
                                    rejected+=1
                                    if rejected>=5:return
                                    continue
                                report('input_connected')
                                try:
                                    result=serve_input(tls,framer,allowed,DesktopInput(allowed))
                                except (EOFError,OSError,ProtocolError):
                                    result='closed'
                                report('input_disconnected',result)
                                return
                        except (ssl.SSLError,TimeoutError,ConnectionError):
                            rejected+=1
                            if rejected>=5:return
            finally:
                try:broadcast(cmd,A_CLEAR,identity)
                except (OSError,subprocess.SubprocessError):pass
