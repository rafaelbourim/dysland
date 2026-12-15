"""Local DWM previews. No capture, encoded frames, or retained window pixels."""
import ctypes as c
from ctypes import wintypes as w

from PySide6.QtCore import QPoint, Qt, QTimer
from PySide6.QtWidgets import QWidget

from adapter import bind, get_pid

dwm=c.WinDLL('dwmapi',use_last_error=True)
H=c.c_void_p
register=bind(dwm,'DwmRegisterThumbnail',c.c_long,w.HWND,w.HWND,c.POINTER(H))
query=bind(dwm,'DwmQueryThumbnailSourceSize',c.c_long,H,c.POINTER(w.SIZE))
unregister=bind(dwm,'DwmUnregisterThumbnail',c.c_long,H)

class Properties(c.Structure):
    _fields_=[('flags',w.DWORD),('dest',w.RECT),('source',w.RECT),('alpha',w.BYTE),
              ('visible',w.BOOL),('client_only',w.BOOL)]

update=bind(dwm,'DwmUpdateThumbnailProperties',c.c_long,H,c.POINTER(Properties))

def is_same_window(hwnd,pid):
    actual=w.DWORD()
    return bool(hwnd and pid and get_pid(hwnd,c.byref(actual)) and pid==actual.value)

class Preview(QWidget):
    def __init__(self):
        super().__init__(None,Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint |
            Qt.WindowType.WindowStaysOnTopHint | Qt.WindowType.WindowDoesNotAcceptFocus |
            Qt.WindowType.WindowTransparentForInput)
        self.setWindowTitle('Dysland | Janela em miniatura')
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating)
        self.setStyleSheet('background:#18212a;border:1px solid #527083')
        self.thumb=None
        self.source=None
        self.active=QTimer(self,interval=300)
        self.active.timeout.connect(self.check_source)

    def dismiss(self):
        self.active.stop()
        if self.thumb:
            unregister(self.thumb)
            self.thumb=None
        self.source=None
        self.hide()

    def check_source(self):
        if not self.source or not is_same_window(*self.source):
            self.dismiss()

    def open_preview(self,hwnd,pid,point,screen):
        self.dismiss()
        if screen is None or not is_same_window(hwnd,pid):
            return False
        self.windowHandle() or self.winId()
        self.windowHandle().setScreen(screen)
        thumb=H()
        if register(int(self.winId()),hwnd,c.byref(thumb)) != 0 or not thumb.value:
            return False
        self.thumb=thumb
        source=w.SIZE()
        if query(thumb,c.byref(source))!=0 or min(source.cx,source.cy)<=0:
            self.dismiss()
            return False
        safe=screen.availableGeometry()
        scale=min(244/source.cx,140/source.cy,max(1,safe.height()-100)/source.cy)
        width=max(12,round(source.cx*scale))
        height=max(12,round(source.cy*scale))
        full_w,full_h=width+12,height+12
        x=max(safe.left(),min(safe.right()-full_w+1,point.x()-full_w//2))
        y=max(safe.top(),point.y()-full_h-6)
        self.setGeometry(x,y,full_w,full_h)
        dpi=screen.devicePixelRatio()
        coord=lambda n: round(n*dpi)
        image_dest=w.RECT(coord(6),coord(6),coord(width+6),coord(height+6))
        props=Properties(0x1|0x4|0x8|0x10,image_dest,w.RECT(),255,True,True)
        if not is_same_window(hwnd,pid) or update(thumb,c.byref(props))!=0:
            self.dismiss()
            return False
        self.source=hwnd,pid
        self.show()
        self.active.start()
        return True

    def closeEvent(self,event):
        self.dismiss()
        super().closeEvent(event)
