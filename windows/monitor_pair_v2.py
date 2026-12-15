"""One-use authentication using the existing Android MonitorWire v2 HMAC."""
from hmac import digest,compare_digest
import secrets,time

def response(secret,host_id,nonce):
    if not (type(secret) is bytes and len(secret)==32 and type(host_id) is bytes and len(host_id)==16 and type(nonce) is bytes and len(nonce)==32):
        raise ValueError("invalid pairing material")
    sub=digest(secret.hex().encode("ascii"),b"luma.external-monitor.v2.auth\0","sha256")
    return digest(sub,b"luma.external-monitor.v2.challenge\0"+nonce+host_id.hex().encode("ascii"),"sha256")

class PairAttempt:
    def __init__(self,host_id,*,clock=time.monotonic,lifetime=60):
        if type(host_id) is not bytes or len(host_id)!=16:raise ValueError("host id required")
        if lifetime is not None and not 1<=lifetime<=120:raise ValueError("invalid expiry")
        self._secret=secrets.token_bytes(32)
        self._id=host_id
        self._clock=clock
        self._until=float("inf") if lifetime is None else clock()+lifetime
        self._nonce=secrets.token_bytes(32)
        self._closed=False
    def local_offer(self):
        if self._closed or self._clock()>=self._until:raise PermissionError("pairing closed")
        return self._id,self._secret
    def challenge(self):
        if self._closed or self._clock()>=self._until:raise PermissionError("pairing closed")
        return self._nonce
    def verify(self,answer):
        if self._closed:return False
        self._closed=True
        expected=response(self._secret,self._id,self._nonce)
        self._secret=None
        return self._clock()<self._until and type(answer) is bytes and len(answer)==32 and compare_digest(expected,answer)
    def cancel(self):
        self._closed=True
        self._secret=None
