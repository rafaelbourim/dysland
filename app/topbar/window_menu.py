"""Window menu Win32 adapter; enumerate only when opened and revalidate before explicit actions."""
from dataclasses import dataclass
import ctypes as c
from ctypes import wintypes as w
import unicodedata
from uuid import uuid4

DIRECTIONS={"left","right","top","bottom"}
MIN_WIDTH,MIN_HEIGHT=320,220

def label(title):
    return ''.join(ch for ch in title if not unicodedata.category(ch).startswith('C')).strip()[:145]

def half(work,direction):
    x,y,r,b=work
    cx,cy=(x+r)//2,(y+b)//2
    dest={"left":(x,y,cx,b),"right":(cx,y,r,b),"top":(x,y,r,cy),"bottom":(x,cy,r,b)}.get(direction)
    if not dest:return None
    x,y,r,b=dest
    return (x,y,r-x,b-y) if r-x>=MIN_WIDTH and b-y>=MIN_HEIGHT else None

@dataclass(frozen=True)
class Row:
    hwnd:int
    pid:int
    thread:int
    title:str
    monitor:int
    snap:bool
    active:bool=False

class MenuSession:
    def __init__(self, native):
        self.native=native
        self.tokens={}

    def open(self):
        self.close()
        if self.native is None:return []
        for row in self.native.rows():
            self.tokens[uuid4().hex]=row
        return [{"key":key,"label":row.title,"snap":row.snap,"active":row.active}
                for key,row in self.tokens.items()]

    def close(self):self.tokens.clear()

    def perform(self,key,action):
        row=self.tokens.pop(key,None)
        if row is None or (action!="focus" and action not in DIRECTIONS):return False
        return self.native.perform(row,action)

class WindowsMenu:
    def __init__(self,base):
        self.base=base
        u=c.WinDLL("user32",use_last_error=True)
        def fn(name,restype,*argtypes):
            result=getattr(u,name); result.argtypes=argtypes; result.restype=restype; return result
        self.normal_style=fn('GetWindowLongPtrW',c.c_ssize_t,w.HWND,c.c_int)
        self.is_window=fn('IsWindow',w.BOOL,w.HWND)
        self.focus=fn('SetForegroundWindow',w.BOOL,w.HWND)
        self.show=fn('ShowWindowAsync',w.BOOL,w.HWND,c.c_int)
        self.position=fn('SetWindowPos',w.BOOL,w.HWND,w.HWND,*([c.c_int]*4),w.UINT)

    def inspect(self,hwnd,foreground=None):
        b=self.base
        if not hwnd or not self.is_window(hwnd) or not b.visible(hwnd):return None
        style=b.style(hwnd,-20)
        if style&0x80 or (b.owner(hwnd,4) and not style&0x40000):return None
        kind=b.label(hwnd,b.class_name,80)
        if kind in {"Shell_TrayWnd","Shell_SecondaryTrayWnd","WorkerW","Progman"}:return None
        pid=w.DWORD()
        thread=b.pid(hwnd,c.byref(pid))
        if not thread or pid.value in (0,b.self_pid):return None
        cloak=w.DWORD()
        if b.attribute(hwnd,14,c.byref(cloak),c.sizeof(cloak))!=0 or cloak.value:return None
        title=label(b.label(hwnd,b.title,146))
        monitor=b.monitor_from(hwnd,0)
        if not title or not monitor:return None
        snap=bool(self.normal_style(hwnd,-16)&0x00040000) and not b.minimized(hwnd) and not b.maximized(hwnd)
        return Row(int(hwnd),pid.value,thread,title,int(monitor),snap,hwnd==foreground)

    def rows(self):
        b=self.base
        rows=[]
        hwnd=b.foreground()
        if hwnd and b.process(hwnd)==b.self_pid:hwnd=b.last_foreground
        @b.callback
        def visit(wnd,_):
            row=self.inspect(wnd,hwnd)
            if row:rows.append(row)
            return len(rows)<48
        b.enum(visit,0)
        return rows

    def work_area(self,monitor):
        b=self.base
        info=b.monitor_info();info.size=c.sizeof(info)
        if not b.monitor_get(monitor,c.byref(info)):return None
        r=info.work
        return r.left,r.top,r.right,r.bottom

    def perform(self,old,action):
        # Never trust a row index or a handle by itself.
        fresh=self.inspect(old.hwnd)
        if not fresh or (old.pid,old.thread,old.title,old.monitor)!=(fresh.pid,fresh.thread,fresh.title,fresh.monitor):
            return False
        if action=="focus":
            if self.base.minimized(fresh.hwnd):
                self.show(fresh.hwnd,9)
            return bool(self.focus(fresh.hwnd))
        if not old.snap or not fresh.snap:return False
        work=self.work_area(fresh.monitor)
        dest=half(work,action) if work else None
        if not dest:return False
        # No activate, no topmost/reorder, no synchronous wait across threads.
        return bool(self.position(fresh.hwnd,None,*dest,0x10|0x4|0x4000))
