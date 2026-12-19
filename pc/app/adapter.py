"""Window enumeration for the dock, with no hooks, injection or Explorer changes."""
import sys

if sys.platform == "win32":
    import ctypes as c
    from ctypes import wintypes as t

    user=c.WinDLL("user32",use_last_error=True)
    dwm=c.WinDLL("dwmapi",use_last_error=True)
    callback=c.WINFUNCTYPE(t.BOOL,t.HWND,t.LPARAM)
    def bind(lib,name,result,*args):
        fn=getattr(lib,name)
        fn.restype,fn.argtypes=result,args
        return fn
    enum=bind(user,"EnumWindows",t.BOOL,callback,t.LPARAM)
    visible=bind(user,"IsWindowVisible",t.BOOL,t.HWND)
    get_title=bind(user,"GetWindowTextW",c.c_int,t.HWND,t.LPWSTR,c.c_int)
    get_pid=bind(user,"GetWindowThreadProcessId",t.DWORD,t.HWND,c.POINTER(t.DWORD))
    get_style=bind(user,"GetWindowLongPtrW",c.c_ssize_t,t.HWND,c.c_int)
    get_owner=bind(user,"GetWindow",t.HWND,t.HWND,t.UINT)
    get_class=bind(user,"GetClassNameW",c.c_int,t.HWND,t.LPWSTR,c.c_int)
    cloaked=bind(dwm,"DwmGetWindowAttribute",c.c_long,t.HWND,t.DWORD,c.c_void_p,t.DWORD)
    restore=bind(user,"ShowWindowAsync",t.BOOL,t.HWND,c.c_int)
    foreground=bind(user,"SetForegroundWindow",t.BOOL,t.HWND)
    minimized=bind(user,"IsIconic",t.BOOL,t.HWND)
    active=bind(user,"GetForegroundWindow",t.HWND)
    post=bind(user,"PostMessageW",t.BOOL,t.HWND,t.UINT,t.WPARAM,t.LPARAM)
    system_menu=bind(user,"GetSystemMenu",t.HMENU,t.HWND,t.BOOL)
    menu_state=bind(user,"GetMenuState",t.UINT,t.HMENU,t.UINT,t.UINT)

    def snapshot():
        from os import getpid
        own_pid=getpid()
        rows=[]
        skipped={"Shell_TrayWnd","Shell_SecondaryTrayWnd","Progman","WorkerW"}
        @callback
        def visit(wnd, _):
            styles=get_style(wnd,-20)
            if not visible(wnd) or (styles & 0x80) or (get_owner(wnd,4) and not styles & 0x40000):
                return True
            flag=t.DWORD()
            if cloaked(wnd,14,c.byref(flag),c.sizeof(flag))==0 and flag.value:
                return True
            pid=t.DWORD()
            if not get_pid(wnd,c.byref(pid)) or pid.value==own_pid:
                return True
            title,cls=c.create_unicode_buffer(256),c.create_unicode_buffer(96)
            if not get_title(wnd,title,len(title)):
                return True
            if get_class(wnd,cls,len(cls)) and cls.value not in skipped:
                rows.append({"id":f"{int(wnd)}:{pid.value}","title":title.value})
            return True
        enum(visit,0)
        return rows

    def activate(identity, *, minimize_active=True):
        try:
            hwnd,pid=map(int,identity.split(":"))
        except (AttributeError,ValueError):
            return False
        current=t.DWORD()
        if not get_pid(hwnd,c.byref(current)) or current.value!=pid or not visible(hwnd):
            return False
        if minimized(hwnd):
            restore(hwnd,9)
        elif minimize_active and active()==hwnd:
            return bool(restore(hwnd,6))
        return bool(foreground(hwnd))
    def window_action(identity,action):
        if action=="focus":
            return activate(identity,minimize_active=False)
        if action!="close":
            return False
        try:hwnd,pid=map(int,identity.split(":"))
        except (AttributeError,ValueError):return False
        current=t.DWORD()
        if not get_pid(hwnd,c.byref(current)) or current.value!=pid or not visible(hwnd):
            return False
        menu=system_menu(hwnd,False)
        state=menu_state(menu,0xF060,0) if menu else 0xffffffff
        if state==0xffffffff or state&3:
            return False
        # A normal close request lets the owner's save/cancel dialog run.
        return bool(post(hwnd,0x0010,0,0))

else:
    def snapshot():
        return []
    def activate(identity, *, minimize_active=True):
        return False

    def window_action(identity,action):
        return False
