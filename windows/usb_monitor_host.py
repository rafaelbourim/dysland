"""Pinned 1823 USB-only transport. ADB reverse may bridge this loopback port.
No listener is opened by this module. The caller owns bind, UI and consent.
"""
import time
from active_session import LocalBurstSession
from monitor_pair_v2 import PairAttempt
from synthetic_host import record,read_record,HELLO,START,START_1823,REQUEST_KEY,HEARTBEAT
AUTH=10
AUTHENTICATED=11
def serve_authenticated(channel,attempt,host_id,source_factory,*,limit=4,on_key_request=False):
    """Already-negotiated TLS socket. No frame source before auth and start."""
    if not 1<=limit<=4 or type(attempt) is not PairAttempt:raise ValueError("diagnostic limits")
    if channel.getpeername()[0]!="127.0.0.1":raise PermissionError("USB or local loopback required")
    channel.settimeout(4)
    nonce=attempt.challenge()
    channel.sendall(record(HELLO,b"2\n"+host_id.hex().encode("ascii")+b"\nDysland USB Monitor\n"+nonce.hex().encode("ascii")))
    _,answer=read_record(channel,{AUTH:(32,32)})
    if not attempt.verify(answer):raise PermissionError("USB pairing refused")
    channel.sendall(record(AUTHENTICATED,b"\x01"))
    _,start=read_record(channel,{START:(3,3)})
    if start!=START_1823:raise PermissionError("Read-only USB START required")
    with source_factory() as source:
        session=LocalBurstSession(source)
        for idx in range(limit):
            if idx and on_key_request:
                read_record(channel,{REQUEST_KEY:(0,0)})
                channel.sendall(record(HEARTBEAT,b""))
            packet=session.video_records(1,force_key=True)[0]
            if not source.still_valid():raise PermissionError("Display changed before sending")
            channel.sendall(packet)
