"""Isolated dependency-safe REQUEST_KEY contract; no live hook or IO."""
from dataclasses import dataclass
from private_avc_pipe import MAX_PAYLOAD
from time import monotonic,monotonic_ns
import re,unittest

@dataclass(frozen=True)
class Packet:
    generation:int
    seq:int
    pts:int
    ready_ns:int
    data:bytes

class ResetGate:
    def __init__(self, prove, request_reset, send, close, *, clock=monotonic, clock_ns=monotonic_ns, accept_pts=None):
        self.prove,self.request_reset,self.send,self.close=prove,request_reset,send,close
        self.clock,self.clock_ns=clock,clock_ns
        self.accept_pts=accept_pts
        self.generation=0
        self.next_seq=0
        self.last_pts=-1
        self.pending=None
        self.until=None
        self.closed=False
    def fail(self,why):
        self.stop()
        raise PermissionError(why)
    def stop(self):
        if not self.closed:
            self.closed=True
            self.close()
    def guard(self):
        if self.closed or not self.prove():self.fail('exact_target_revoked')
        if self.pending is not None and self.clock()>=self.until:self.fail('decoder_refresh_timed_out')
    def key_request(self):
        self.guard()
        if self.pending is not None:return False
        self.pending=self.generation+1
        self.until=self.clock()+0.65
        try:self.request_reset(self.pending)
        except BaseException:
            self.stop();raise
        return True
    def deliver(self,p):
        self.guard()
        if (type(p) is not Packet or any(type(i) is not int for i in (p.generation,p.seq,p.pts,p.ready_ns)) or
            not 0 <= p.generation <= 75*60 or p.seq<0 or p.pts<0 or type(p.data) is not bytes
            or not 0<len(p.data)<=MAX_PAYLOAD):
            self.fail('invalid_epoch_packet')
        if self.pending is not None and p.generation==self.generation:
            # Only unsent AUs from the cancelled old dependency chain are ignored.
            # All output is gated until the real new encoder's first complete IDR.
            return False
        next_generation=self.pending if self.pending is not None else self.generation
        expected_seq=0 if self.pending is not None else self.next_seq
        if p.generation!=next_generation or p.seq!=expected_seq or p.pts<=self.last_pts:
            self.fail('wrong_epoch_sequence')
        age=self.clock_ns()-p.ready_ns
        if age<0:self.fail('invalid_future_packet')
        if age>150_000_000:
            if self.pending is None:
                self.key_request()
            else:
                # Retire an expired refresh as a whole. A retry never
                # extends the original 650 ms safety deadline.
                self.guard()
                self.generation=self.pending
                self.pending+=1
                try:self.request_reset(self.pending)
                except BaseException:
                    self.stop()
                    raise
            self.last_pts=p.pts
            return False
        types={unit[0]&31 for unit in re.split(rb"\x00\x00(?:\x00)?\x01",p.data)[1:] if unit}
        key=5 in types
        if not ({1,5}&types) or (expected_seq==0 and not {5,7,8}.issubset(types)):
            self.fail('missing_full_decoder_refresh')
        self.guard()
        try:
            if self.accept_pts is not None:self.accept_pts(p.pts)
            self.send(key,p.data)
        except BaseException:
            self.stop();raise
        self.generation,self.next_seq,self.last_pts=next_generation,p.seq+1,p.pts
        self.pending,self.until=None,None
        return True
