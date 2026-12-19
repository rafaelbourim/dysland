"""Scope changes to Explorer taskbar while Luma is open; restore on exit."""
import ctypes as c
from ctypes import wintypes as w
from pathlib import Path
import sys, os

folder=Path(os.environ.get('LOCALAPPDATA', Path.home()))/'DyslandPC'
folder.mkdir(parents=True,exist_ok=True)
flag=folder/'mostrar-barra-nativa'
user=c.WinDLL('user32',use_last_error=True)
kernel=c.WinDLL('kernel32',use_last_error=True)
wndproc=c.WINFUNCTYPE(w.BOOL,w.HWND,w.LPARAM)
def bind(d,name,ret,*args):
    f=getattr(d,name);f.restype=ret;f.argtypes=args;return f
walker=bind(user,'EnumWindows',w.BOOL,wndproc,w.LPARAM)
shell=bind(user,'GetShellWindow',w.HWND)
owner=bind(user,'GetWindowThreadProcessId',w.DWORD,w.HWND,c.POINTER(w.DWORD))
cls=bind(user,'GetClassNameW',c.c_int,w.HWND,w.LPWSTR,c.c_int)
visible=bind(user,'IsWindowVisible',w.BOOL,w.HWND)
show=bind(user,'ShowWindowAsync',w.BOOL,w.HWND,c.c_int)
openproc=bind(kernel,'OpenProcess',w.HANDLE,w.DWORD,w.BOOL,w.DWORD)
mutex=bind(kernel,'CreateMutexW',w.HANDLE,c.c_void_p,w.BOOL,w.LPCWSTR)
wait=bind(kernel,'WaitForSingleObject',w.DWORD,w.HANDLE,w.DWORD)
close=bind(kernel,'CloseHandle',w.BOOL,w.HANDLE)
register=bind(user,'RegisterHotKey',w.BOOL,w.HWND,c.c_int,w.UINT,w.UINT)
unregister=bind(user,'UnregisterHotKey',w.BOOL,w.HWND,c.c_int)
peek=bind(user,'PeekMessageW',w.BOOL,c.POINTER(w.MSG),w.HWND,w.UINT,w.UINT,w.UINT)
def bars():
    result={}
    pid=w.DWORD()
    h=shell()
    if not h or not owner(h,c.byref(pid)) or not pid.value:return result
    @wndproc
    def visit(h,_):
        name=c.create_unicode_buffer(64);child=w.DWORD()
        if cls(h,name,64) and name.value in ('Shell_TrayWnd','Shell_SecondaryTrayWnd'):
            owner(h,c.byref(child))
            if child.value==pid.value:result[int(h)]=child.value
        return True
    walker(visit,0)
    return result
def restore(hidden):
    current=bars()
    for h,pid in hidden.items():
        if current.get(h)==pid:show(h,4)
    hidden.clear()
def watch(pid):
    m=mutex(None,False,r'Local\DyslandPCTaskbar20261214')
    if not m:return 2
    if c.get_last_error()==183:close(m);return 0
    proc=openproc(0x100000,False,pid)
    if not proc:close(m);return 3
    key=register(None,49,0x4007,0x54)
    hidden={}; prior=None
    try:
        msg=w.MSG()
        while wait(proc,110)==258:
            while peek(c.byref(msg),None,0x312,0x312,1):
                if msg.wParam==49:
                    if flag.exists():flag.unlink(missing_ok=True)
                    else:flag.touch()
            current=bars()
            if not flag.exists():
                hidden={h:p for h,p in hidden.items() if current.get(h)==p}
                for h,p in current.items():
                    if visible(h):hidden[h]=p;show(h,0)
            elif hidden:restore(hidden)
            state=(not flag.exists(),len(current),sum(not visible(h) for h in current),bool(key))
            if state!=prior:
                (folder/'barra-nativa.log').write_text('guard=%d shell_bars=%d hidden=%d hotkey=%d\n'%state,encoding='ascii')
                prior=state
        return 0
    finally:
        restore(hidden)
        if key:unregister(None,49)
        close(proc);close(m)
if __name__=='__main__':
    if sys.argv[1:]==['--inspect']:
        print([(h,bool(visible(h))) for h in bars()])
    elif sys.argv[1:]==['--restore']:
        flag.touch()
        for h in bars():show(h,4)
    elif len(sys.argv)==3 and sys.argv[1]=='--watch':
        sys.exit(watch(int(sys.argv[2])))
