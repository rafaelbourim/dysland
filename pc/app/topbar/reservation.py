"""Reserve space for Luma's real Windows top bars, without covering app menus."""
import ctypes as c
from ctypes import wintypes as w
from PySide6.QtCore import QAbstractNativeEventFilter,QTimer

class AppBarData(c.Structure):
    _fields_=[("size",w.DWORD),("hwnd",w.HWND),("callback",w.UINT),("edge",w.UINT),
              ("rect",w.RECT),("parameter",c.c_ssize_t)]

class TopReservations(QAbstractNativeEventFilter):
    def __init__(self,app,native,parent):
        super().__init__()
        self.app=app
        self.native=native
        self.entries={}
        self.send=c.WinDLL("shell32",use_last_error=True).SHAppBarMessage
        self.send.argtypes=(w.DWORD,c.POINTER(AppBarData))
        self.send.restype=c.c_size_t
        reg=c.WinDLL("user32").RegisterWindowMessageW
        reg.argtypes=(w.LPCWSTR,);reg.restype=w.UINT
        self.message=reg("DyslandPC.TopBar.AppBar.Callback.v1")
        self.shell_restarted=reg("TaskbarCreated")
        self.timer=QTimer(parent,interval=0,singleShot=True)
        self.timer.timeout.connect(self.refresh)
        app.installNativeEventFilter(self)

    def nativeEventFilter(self,event_type,message):
        if self.entries:
            try:
                msg=c.cast(int(message),c.POINTER(w.MSG)).contents
                if msg.message==self.message and msg.hWnd in self.entries and msg.wParam==1:
                    self.timer.start()
                elif msg.message==self.shell_restarted:
                    for value in self.entries.values():
                        value["registered"]=False
                        value["box"]=None
                    self.timer.start()
            except (TypeError,ValueError,AttributeError):
                pass
        return False,0

    def register(self,view,position):
        hwnd=int(view.winId())
        self.entries[hwnd]={"registered":False,"position":position,"box":None}
        position()

    def refresh(self):
        for value in tuple(self.entries.values()):
            value["position"]()

    def layout(self,view,screen):
        hwnd=int(view.winId())
        item=self.entries.get(hwnd)
        if item is None or not self.message:
            return None
        handle=self.native.monitor_from(hwnd,0)
        info=self.native.monitor_info();info.size=c.sizeof(info)
        if not handle or not self.native.monitor_get(handle,c.byref(info)):
            return None
        q=screen.geometry();dpi=screen.devicePixelRatio()
        b=info.full
        # Qt on Windows keeps the physical monitor position even when its logical
        # width/height are scaled. Double-check the HWND cannot reserve a neighbour.
        if (b.left,b.top)!=(q.x(),q.y()) or b.right-b.left<64 or b.bottom-b.top<90:
            return None
        data=AppBarData(c.sizeof(AppBarData),hwnd,self.message,1,
                        w.RECT(b.left,b.top,b.right,b.top+round(28*dpi)),0)
        if not item["registered"]:
            if not self.send(0,c.byref(data)):return None
            item["registered"]=True
        self.send(2,c.byref(data))
        rect=data.rect
        rect.bottom=rect.top+round(28*dpi)
        if not (b.left<=rect.left<rect.right<=b.right and b.top<=rect.top<rect.bottom<=b.bottom):
            self.send(1,c.byref(data))
            item["registered"]=False
            item["box"]=None
            return None
        proposed=(rect.left,rect.top,rect.right,rect.bottom)
        if proposed!=item["box"]:
            self.send(3,c.byref(data))
            item["box"]=(rect.left,rect.top,rect.right,rect.bottom)
        l,t,r,bot=item["box"]
        return (q.x()+round((l-b.left)/dpi),q.y()+round((t-b.top)/dpi),
                round((r-l)/dpi),round((bot-t)/dpi),dpi)

    def remove(self,view):
        hwnd=int(view.winId())
        item=self.entries.pop(hwnd,None)
        if item and item["registered"]:
            data=AppBarData(c.sizeof(AppBarData),hwnd)
            self.send(1,c.byref(data))

    def close(self):
        self.timer.stop()
        self.app.removeNativeEventFilter(self)
