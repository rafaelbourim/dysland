"""Minimal authored AVC baseline, all-intra PCM macroblocks; fixture only."""
from itertools import repeat
WIDTH,HEIGHT=160,96

class Bits:
    def __init__(self): self.data=bytearray(); self.cur=0; self.used=0
    def bit(self,x):
        self.cur=(self.cur<<1)|int(bool(x));self.used+=1
        if self.used==8:
            self.data.append(self.cur);self.cur=0;self.used=0
    def raw(self,x,n):
        for shift in reversed(range(n)):self.bit((x>>shift)&1)
    def ue(self,x):
        value=x+1; n=value.bit_length()
        for _ in range(n-1):self.bit(0)
        self.raw(value,n)
    def se(self,x): self.ue(-2*x if x<=0 else 2*x-1)
    def align(self):
        while self.used:self.bit(0)
    def rbsp(self):self.bit(1);self.align();return self.data

def nal(kind,b):
    escaped=bytearray()
    zeros=0
    for value in b:
        if zeros==2 and value<=3: escaped.append(3);zeros=0
        escaped.append(value)
        zeros=zeros+1 if value==0 else 0
    return b'\x00\x00\x00\x01'+bytes([kind])+bytes(escaped)

def frame(index):
    s=Bits()
    for item in (66,0xC0,10):s.raw(item,8)
    for item in (0,0,2,1):s.ue(item)
    s.bit(0)
    s.ue(WIDTH//16-1);s.ue(HEIGHT//16-1)
    for item in (1,1,0,0):s.bit(item)
    p=Bits()
    p.ue(0);p.ue(0);p.bit(0);p.bit(0)
    p.ue(0);p.ue(0);p.ue(0);p.bit(0);p.raw(0,2)
    p.se(0);p.se(0);p.se(0);p.bit(1);p.bit(0);p.bit(0)
    i=Bits()
    i.ue(0);i.ue(2);i.ue(0);i.raw(0,4);i.ue(index%16);i.bit(0);i.bit(0)
    i.se(0);i.ue(1)
    for row in range(HEIGHT//16):
        for col in range(WIDTH//16):
            i.ue(25);i.align()
            marker=(col-index*2)%(WIDTH//16) in (0,1)
            y=210 if marker else 58+row*16+col*3
            i.data.extend(bytes(repeat(y,256)))
            i.data.extend(bytes(repeat(90+row*8,64)))
            i.data.extend(bytes(repeat(150+col*3,64)))
    return nal(0x67,s.rbsp())+nal(0x68,p.rbsp())+nal(0x65,i.rbsp())
