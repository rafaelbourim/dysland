"""Synthetic WGC→GPU→H264 guard seam. No WGC API, production import or I/O."""
from dataclasses import dataclass
from threading import get_ident

@dataclass(frozen=True)
class Epoch:
    pair: object
    attempt: object
    target: tuple
    mode: tuple
    width: int
    height: int
    device: object

@dataclass(frozen=True)
class Surface:
    epoch: Epoch
    device: object
    width: int
    height: int
    format: str
    timestamp: int
    value: object

class Rejected(PermissionError): pass

class GuardedRoute:
    def __init__(self, epoch, *, gesture, paired_attempt, allowed, binding, reset_encoder):
        if (not isinstance(epoch,Epoch) or gesture is not True or
            (epoch.width,epoch.height) not in ((1200,1920),(1920,1200)) or
            (epoch.width,epoch.height)!=epoch.mode[:2]):
            raise Rejected("explicit Galaxy gesture and approved native mode are required")
        self.epoch=epoch
        self.paired_attempt=paired_attempt
        self.allowed=allowed
        self.binding=binding
        self.reset_encoder=reset_encoder
        self.owner=get_ident()
        self.ended=False
        self.busy=False
        self.last=None
        self._guard()

    def _guard(self):
        if (self.ended or not self.allowed() or
            self.paired_attempt()!=(self.epoch.pair,self.epoch.attempt) or
            self.binding()!=(self.epoch.target,self.epoch.mode) or
            not self.allowed() or self.ended):
            raise Rejected("epoch no longer authorized")

    def _layout(self, frame, format, timestamp=None):
        e=self.epoch
        if (not isinstance(frame,Surface) or frame.epoch is not e or
            frame.device is not e.device or frame.value is None or
            (frame.width,frame.height,frame.format)!=(e.width,e.height,format) or
            type(frame.timestamp) is not int or
            (timestamp is not None and timestamp!=frame.timestamp)):
            raise Rejected("unexpected surface identity, provenance or native layout")

    def close(self):
        if get_ident()!=self.owner:raise Rejected("close on owner thread only")
        if not self.ended:
            self.ended=True
            self.reset_encoder()

    def process(self, bgra, *, blt, encode, send):
        if get_ident()!=self.owner or self.busy:raise Rejected("only synchronous owner may borrow")
        self.busy=True
        try:
            self._guard()
            self._layout(bgra,"BGRA8")
            if self.last is not None and bgra.timestamp<=self.last: raise Rejected("old source frame")
            nv12=blt(bgra)
            self._guard()
            self._layout(nv12,"NV12",bgra.timestamp)
            packet=encode(nv12,self.last is None)
            if type(packet) is not bytes or not packet:raise Rejected("encoder did not emit complete packet")
            self._guard()
            # send emits nothing buffered across calls; partial failure ends this encoder epoch.
            send(packet)
            self.last=bgra.timestamp
        except BaseException:
            self.close()
            raise
        finally:
            self.busy=False
