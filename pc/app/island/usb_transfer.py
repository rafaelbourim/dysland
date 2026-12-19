"""Foreground Dysland transfer UI for the Windows island; no Tk/dialogs."""
from __future__ import annotations
import io
import json
import os
import secrets
import socket
import stat
import subprocess
import sys
import threading
import time
from pathlib import Path
from PySide6.QtCore import QObject, Property, Signal, Slot, QUrl, QStandardPaths
from PySide6.QtGui import QGuiApplication
from .windows_shelf import fingerprint

LUMA = Path(__file__).resolve().parents[3]
TRANSFER = LUMA / "Dysland-Island-Exchange-Candidate" / "windows"
HOST = LUMA / "Remote-Windows-Monitor-Mode-Binding-Candidate"

def safe_destination(downloads, name):
    # Names and sizes have already passed usb_file_wire.meta. Keep all incoming data local.
    folder = downloads / "Dysland"
    if not folder.is_absolute() or len(folder.drive) != 2 or folder.drive[1] != ":":
        raise OSError("local download folder required")
    def check(p):
        info = p.lstat()
        if not stat.S_ISDIR(info.st_mode) or p.is_symlink() or (
                getattr(info, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT):
            raise OSError("non-local destination")
    for part in reversed([downloads, *downloads.parents]):
        check(part)
    folder.mkdir(exist_ok=True)
    check(folder)
    original = Path(name)
    for idx in range(1000):
        filename = name if idx == 0 else f"{original.stem} ({idx}){original.suffix}"
        p = folder / filename
        if not os.path.lexists(p):
            return p
    raise OSError("no unique filename")

class IslandUsb(QObject):
    changed = Signal()
    _event = Signal(object)

    def __init__(self, parent=None, *, fixture=False, shelf=None):
        super().__init__(parent)
        self._available=fixture or (TRANSFER.joinpath("usb_file_host.py").is_file() and HOST.joinpath("dysland_usb.py").is_file())
        self._fixture=fixture
        self._shelf=shelf
        self._busy=False
        self._status=""
        self._pending=""
        self._preview=""
        self._progress=-1
        self._cancel=threading.Event()
        self._decision=None
        self._peer=None
        self._event.connect(self._consume)

    available=Property(bool,lambda s:s._available,constant=True)
    busy=Property(bool,lambda s:s._busy,notify=changed)
    status=Property(str,lambda s:s._status,notify=changed)
    pending=Property(str,lambda s:s._pending,notify=changed)
    preview=Property(str,lambda s:s._preview,notify=changed)
    progress=Property(int,lambda s:s._progress,notify=changed)

    def _consume(self,msg):
        kind,value=msg
        if kind=="status":self._status=value
        elif kind=="offer":self._pending,self._decision=value
        elif kind=="progress":self._progress=value
        elif kind=="preview":self._preview=value
        elif kind=="done":
            self._status=value
            self._busy=False
            self._pending=""
            self._decision=None
            self._progress=-1
        self.changed.emit()

    def _start(self, direction, path=None, data=None):
        if self._busy or not self._available:return False
        if self._fixture:
            self._status="Modo de teste"
            self.changed.emit()
            return True
        self._cancel=threading.Event()
        self._status="Preparando USB"
        self._busy=True
        self._pending=""
        self._progress=-1
        self.changed.emit()
        identity=fingerprint(path) if path is not None else None
        root=Path(QStandardPaths.writableLocation(QStandardPaths.StandardLocation.DownloadLocation))
        threading.Thread(target=self._work,args=(direction,path,identity,data,root),name="Dysland island USB",daemon=True).start()
        return True

    @Slot()
    def listen(self):
        self._start("receive")

    @Slot(str,result=bool)
    def sendText(self,text):
        if not text.strip():
            return False
        if len(text)>65536 or len(text.encode("utf-8",errors="replace"))>65536:
            self._consume(("status","O texto passa de 64 KiB."))
            return False
        return self._start("send",data=text)

    @Slot(QUrl,result=bool)
    def sendFile(self,url):
        if not url.isLocalFile() or url.host() not in ("","localhost"):
            self._consume(("status","Escolha um arquivo local."))
            return False
        p=Path(url.toLocalFile())
        if fingerprint(p) is None:
            self._consume(("status","Arquivo local indisponível."))
            return False
        return self._start("send",path=p)

    @Slot(str,result=bool)
    def sendReference(self,key):
        if not self._shelf:return False
        try:return self.sendFile(QUrl.fromLocalFile(self._shelf.open_event_reference(self._shelf.event_reference(key))))
        except ValueError:
            self._consume(("status","O arquivo da prateleira mudou."))
            return False

    @Slot(bool)
    def decide(self,accepted):
        if self._decision is not None:
            flag,answer=self._decision
            answer[0]=accepted
            flag.set()
            self._pending=""
            self._decision=None
            self.changed.emit()

    @Slot()
    def cancel(self):
        self._cancel.set()
        self.decide(False)
        peer=self._peer
        if peer is not None:
            try:peer.shutdown(socket.SHUT_RDWR)
            except OSError:pass

    close=cancel

    @Slot()
    def copyText(self):
        if self._preview:
            QGuiApplication.clipboard().setText(self._preview)
            self._consume(("status","Texto copiado"))

    @Slot()
    def clearPreview(self):
        self._preview=""
        self.changed.emit()

    def _approval(self,name,size):
        ready=threading.Event()
        answer=[False]
        kib=f"{(size+1023)//1024:,}".replace(",",".")
        self._event.emit(("offer",(f"{name} · {kib} KB",(ready,answer))))
        start=time.monotonic()
        while not self._cancel.is_set() and time.monotonic()-start < 55:
            if ready.wait(.2):return answer[0] and not self._cancel.is_set()
        return False

    def _work(self,direction,path,identity,data,downloads):
        result="Transferência não concluída"
        try:
            for import_path in (str(TRANSFER),str(HOST)):
                if import_path not in sys.path:sys.path.append(import_path)
            from usb_file_host import tunnel, target, PREFIX, RECEIVER
            from usb_file_wire import authorize, meta, receive, transmit
            from usb_text import TEXT_NAME, can_preview, text_target, validate_text
            import dysland_usb as api
            payload=validate_text(data) if data is not None else None
            if path is not None:
                if not identity or fingerprint(path)!=identity:raise OSError("changed")
                meta(path.name,identity[2])
            serial=json.loads((HOST/"usb-settings"/"galaxy.json").read_text(encoding="utf-8"))["usb_serial"]
            if not isinstance(serial,str) or not api.re.fullmatch(r"[A-Za-z0-9_-]{4,64}",serial):
                raise PermissionError("invalid enrollment")
            adb,openssl=api.host_tools(HOST/"usb-settings"/"host-paths.json") if hasattr(api,"host_tools") else (api.ADB,api.OPENSSL)
            cmd=api.exact_device(adb)
            if cmd[-1]!=serial or not api.unlocked():raise PermissionError("paired USB required")
            if self._cancel.is_set():return
            nonce,token=secrets.token_hex(16),secrets.token_hex(32)
            last=-1
            def progress(done,total):
                nonlocal last
                if self._cancel.is_set() or not api.unlocked():raise OSError("interrupted")
                percent=100 if not total else 100*done//total
                if percent>=last+5 or percent==100:
                    self._event.emit(("progress",min(percent,99)))
                    last=percent
            def announce(action,*args):
                response=api.quiet_run(cmd+["shell","am","broadcast","-a",PREFIX+action,"-n",RECEIVER,*args],capture_output=True,text=True,timeout=8)
                return response.returncode==0 and bool(api.re.search(r"Broadcast completed:\s*result=30\b",response.stdout))
            def choose(name,size):
                if not self._approval(name,size) or not api.unlocked():return None
                if can_preview(name,size):return text_target()
                p=safe_destination(downloads,name)
                stream,commit,abort=target(p,size)
                def keep():
                    saved=commit()
                    # Keep standard Windows downloaded-file warnings when the file is later opened manually.
                    try:
                        with open(str(saved)+":Zone.Identifier","x",encoding="ascii") as mark:
                            mark.write("[ZoneTransfer]\nZoneId=3\n")
                    except OSError:
                        pass
                    return saved
                return stream,keep,abort
            with api.tls_identity(openssl) as (ctx,pin), socket.socket(socket.AF_INET,socket.SOCK_STREAM) as server:
                server.bind(("127.0.0.1",0));server.listen(1);server.settimeout(.5)
                with tunnel(api,cmd,server.getsockname()[1]):
                    try:
                        if not announce("OFFER_FILES_USB","--es","usb_port","59715","--es","usb_id",nonce,
                                        "--es","usb_fingerprint",pin,"--es","usb_code",token,"--es","usb_direction",direction):
                            raise OSError("offer refused")
                        self._event.emit(("status","Aguardando Galaxy"))
                        deadline=time.monotonic()+89
                        while time.monotonic()<deadline and not self._cancel.is_set() and api.unlocked():
                            try:
                                raw,address=server.accept()
                                break
                            except socket.timeout:continue
                        else:
                            result="Oferta encerrada"
                            return
                        with raw:
                            if address[0]!="127.0.0.1":raise PermissionError("loopback only")
                            raw.settimeout(12)
                            self._peer=raw
                            with ctx.wrap_socket(raw,server_side=True) as secure,secure.makefile("rwb") as flow:
                                self._peer=secure
                                secure.settimeout(65)
                                authorize(flow,flow,nonce,token)
                                if not api.unlocked() or self._cancel.is_set():raise PermissionError("locked")
                                if direction=="send":
                                    if payload is not None:
                                        with io.BytesIO(payload) as fd:transmit(flow,flow,fd,TEXT_NAME,len(payload),progress)
                                    else:
                                        if fingerprint(path)!=identity:raise OSError("changed")
                                        with path.open("rb") as fd:
                                            info=os.fstat(fd.fileno())
                                            if (info.st_dev,info.st_ino,info.st_size,info.st_mtime_ns)!=identity:
                                                raise OSError("changed after opening")
                                            transmit(flow,flow,fd,path.name,identity[2],progress)
                                    result="Enviado ao Galaxy"
                                else:
                                    received=receive(flow,flow,choose,progress)
                                    if isinstance(received,str):
                                        self._event.emit(("preview",received));result="Texto recebido"
                                    elif received is not None:result=f"Salvo em Downloads / Dysland: {received.name}"
                                    else:result="Oferta recusada"
                    finally:
                        try:announce("CLEAR_FILES_USB","--es","usb_id",nonce)
                        except (OSError,subprocess.SubprocessError):pass
        except (ValueError,OSError,EOFError,ImportError,KeyError,UnicodeError,subprocess.SubprocessError):
            result="Confira o cabo e a confirmação no Galaxy."
        finally:
            self._peer=None
            self._event.emit(("done","Cancelado" if self._cancel.is_set() else result))
