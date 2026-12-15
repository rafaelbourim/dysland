"""A deterministic in-memory provider now; a real IddCx swapchain is separate."""
from dataclasses import dataclass
from typing import Protocol
@dataclass(frozen=True)
class FrameGeometry:
    width:int=320
    height:int=192
class FrameProvider(Protocol):
    geometry:FrameGeometry
    def frame_nv12(self,n:int)->bytes: ...
class SyntheticProvider:
    geometry=FrameGeometry()
    def frame_nv12(self,n):
        width,height=self.geometry.width,self.geometry.height
        y=bytearray([60])*(width*height)
        start=(n%8)*32
        for line in range(0,height):
            at=line*width+start
            y[at:at+28]=bytes([208])*28
        return bytes(y)+bytes([96,160])*(width*height//4)
