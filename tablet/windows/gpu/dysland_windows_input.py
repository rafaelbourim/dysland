"""Ordinary user desktop only; intentionally no elevated desktop or shell bridge."""
import ctypes as c
from ctypes import wintypes as w

MOUSE,KEYBOARD=0,1
UP,UNICODE,EXTENDED=2,4,1
MOVE,L_DOWN,L_UP,R_DOWN,R_UP,WHEEL=1,2,4,8,16,0x800
VK={'backspace':0x08,'enter':0x0D,'tab':0x09,'escape':0x1B,'delete':0x2E,
    'left':0x25,'up':0x26,'right':0x27,'down':0x28,'home':0x24,'end':0x23,'space':0x20}
EXTENDED_VK=frozenset(('left','up','right','down','home','end','delete'))

class Mouse(c.Structure):
    _fields_=[('x',w.LONG),('y',w.LONG),('data',w.DWORD),('flags',w.DWORD),
              ('time',w.DWORD),('extra',c.c_size_t)]
class Key(c.Structure):
    _fields_=[('vk',w.WORD),('scan',w.WORD),('flags',w.DWORD),('time',w.DWORD),('extra',c.c_size_t)]
class Packet(c.Union):
    _fields_=[('mouse',Mouse),('key',Key)]
class Input(c.Structure):
    _anonymous_=('packet',)
    _fields_=[('type',w.DWORD),('packet',Packet)]

def mouse(flags,x=0,y=0,data=0):
    return Input(MOUSE,Packet(mouse=Mouse(x,y,data & 0xffffffff,flags,0,0)))
def key(vk,scan,flags):
    return Input(KEYBOARD,Packet(key=Key(vk,scan,flags,0,0)))
def build(ev):
    kind,*p=ev
    if kind=='move':
        return (mouse(MOVE,*p),) if p!=[0,0] else ()
    if kind=='scroll':
        return (mouse(WHEEL,data=p[0]),) if p[0] else ()
    if kind=='click':
        down,up=(L_DOWN,L_UP) if p[0]=='left' else (R_DOWN,R_UP)
        return (mouse(down),mouse(up))*p[1]
    if kind=='text':
        raw=p[0].encode('utf-16-le')
        return tuple(
            key(0,int.from_bytes(raw[i:i+2],'little'),flag)
            for i in range(0,len(raw),2) for flag in (UNICODE,UNICODE|UP))
    if kind=='key':
        flags=EXTENDED if p[0] in EXTENDED_VK else 0
        return key(VK[p[0]],0,flags),key(VK[p[0]],0,flags|UP)
    return ()
class DesktopInput:
    def __init__(self,allowed):
        self.allowed=allowed
        self._send=c.WinDLL('user32',use_last_error=True).SendInput
        self._send.argtypes=(w.UINT,c.POINTER(Input),c.c_int)
        self._send.restype=w.UINT
    def __call__(self,ev):
        if not self.allowed():raise PermissionError('desktop no longer available')
        packets=build(ev)
        if not packets:return
        arr=(Input*len(packets))(*packets)
        sent=self._send(len(arr),arr,c.sizeof(Input))
        if sent!=len(arr):
            # If Windows accepted only half a tap, release the same primitive,
            # not any unrelated physical key that the person might be holding.
            if sent and sent%2 and ev[0] in ('key','click','text') and self.allowed():
                release=(Input*1)(packets[sent])
                self._send(1,release,c.sizeof(Input))
            raise PermissionError('Windows refused input on this desktop')
