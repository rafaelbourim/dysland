"""Luma Monitor 1823 v1 protocol loopback fixture; never captures or injects input."""
from __future__ import annotations
import argparse, hashlib, ipaddress, os, secrets, shutil, socket, ssl, struct, subprocess, tempfile
from pathlib import Path
from threading import Thread
import h264_fixture

HELLO,START,VIDEO,ERROR,HEARTBEAT,REQUEST_KEY,POINTER=range(1,8)
MAX_FRAME=4*1024*1024
LOOPBACK='127.0.0.1'
SERVER_LABEL='Luma Monitor synthetic proof'
START_1823=bytes((30,1,0))

def record(kind, data):
    if len(data)>MAX_FRAME:raise ValueError('packet too large')
    return struct.pack('!BI',kind,len(data))+data

def read_exact(sock,n):
    data=bytearray()
    while len(data)<n:
        chunk=sock.recv(n-len(data))
        if not chunk:raise EOFError('stream closed')
        data.extend(chunk)
    return bytes(data)

def read_record(sock, allowed):
    kind,n=struct.unpack('!BI',read_exact(sock,5))
    if kind not in allowed or not allowed[kind][0]<=n<=allowed[kind][1]:
        raise ValueError('unsupported command or record size')
    return kind,read_exact(sock,n)

class HostFixture:
    """A test-only, single-use ephemeral socket and identity, 127.0.0.1 fixed."""
    def __init__(self,openssl,*,owned_frames=None):
        self.openssl=str(openssl);self.socket=None;self.folder=None;self.worker=None
        self.results={'start':0,'video':0,'heartbeat':0,'key_request':0,'input_applied':0}
        self.problem=None
        self._owned_frames=owned_frames or h264_fixture.frame
    def __enter__(self):
        with tempfile.TemporaryDirectory(prefix='luma-monitor-crypto-') as folder:
            key,cert=Path(folder)/'server.key',Path(folder)/'server.pem'
            subprocess.run([self.openssl,'req','-x509','-newkey','rsa:2048','-nodes','-sha256',
                '-subj','/CN=Luma Monitor synthetic 127.0.0.1','-days','1','-keyout',str(key),'-out',str(cert)],
                 stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=True,timeout=8)
            self.pin=hashlib.sha256(ssl.PEM_cert_to_DER_cert(cert.read_text(encoding='ascii'))).hexdigest()
            self.tls=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            self.tls.minimum_version=ssl.TLSVersion.TLSv1_2
            self.tls.load_cert_chain(str(cert),str(key))
        self.host_id=secrets.token_hex(16)
        self.socket=socket.socket(socket.AF_INET,socket.SOCK_STREAM)
        try:
            self.socket.bind((LOOPBACK,0))
            self.socket.listen(1)
            self.socket.settimeout(4)
            self.port=self.socket.getsockname()[1]
            self.worker=Thread(target=self._serve,daemon=True,name='LumaMonitorLoopback')
            self.worker.start()
            return self
        except BaseException:
            self.socket.close()
            raise
    def __exit__(self,*args):
        if self.worker:self.worker.join(6)
        if self.socket:self.socket.close()
        if self.worker and self.worker.is_alive():raise RuntimeError('Fixture worker did not exit')
    def _serve(self):
        try:
            with self.socket:
                raw,address=self.socket.accept()
                with raw:
                    if not ipaddress.ip_address(address[0]).is_loopback:raise ValueError('loopback only')
                    raw.settimeout(2)
                    with self.tls.wrap_socket(raw,server_side=True) as channel:
                        channel.sendall(record(HELLO,('1\n'+self.host_id+'\n'+SERVER_LABEL).encode()))
                        kind,start=read_record(channel,{START:(3,3)})
                        if kind!=START or start!=START_1823:raise ValueError('unexpected START')
                        self.results['start']+=1
                        channel.sendall(record(VIDEO,b'\1'+self._owned_frames(0)))
                        self.results['video']+=1
                        # Once input is offered by the legacy client, no pointer event is ever accepted.
                        kind,_=read_record(channel,{REQUEST_KEY:(0,0)})
                        if kind!=REQUEST_KEY:raise ValueError('input not allowed')
                        self.results['key_request']+=1
                        channel.sendall(record(HEARTBEAT,b''))
                        self.results['heartbeat']+=1
                        channel.sendall(record(VIDEO,b'\1'+self._owned_frames(1)))
                        self.results['video']+=1
                        channel.sendall(record(ERROR,b'synthetic fixture complete; no desktop input'))
        except (OSError,EOFError,ValueError) as e:
            self.problem=type(e).__name__

def connect_owned(host, pin):
    # This context connects only to this test-owned self-signed fixture.
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    ctx.check_hostname=False
    ctx.verify_mode=ssl.CERT_NONE
    with socket.create_connection((LOOPBACK,host.port),timeout=3) as raw:
        with ctx.wrap_socket(raw,server_hostname=LOOPBACK) as channel:
            actual=hashlib.sha256(channel.getpeercert(binary_form=True)).hexdigest()
            if not secrets.compare_digest(actual,pin):raise ValueError('TLS pin mismatch')
            hello=read_record(channel,{HELLO:(1,256)})
            assert hello==(HELLO,('1\n'+host.host_id+'\n'+SERVER_LABEL).encode())
            channel.sendall(record(START,START_1823))
            video0=read_record(channel,{VIDEO:(2,MAX_FRAME)})[1]
            channel.sendall(record(REQUEST_KEY,b''))
            assert read_record(channel,{HEARTBEAT:(0,0)})==(HEARTBEAT,b'')
            video1=read_record(channel,{VIDEO:(2,MAX_FRAME)})[1]
            assert read_record(channel,{ERROR:(1,1024)})[0]==ERROR
            return video0,video1
