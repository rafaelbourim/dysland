"""Exact RB shader underlay with a conservative per-window eligibility gate.
The app never captures its own windows or saves pixels. Unsupported compositions
remain physically transparent instead of using an invented or stale texture.
"""
import ctypes as c
from ctypes import wintypes as w
import itertools
import math
import os
import queue
import sys
import threading
import time
from PySide6.QtCore import Property, QRectF, QPointF, QTimer, Signal
from PySide6.QtGui import QImage
from PySide6.QtQml import qmlRegisterType
from PySide6.QtQuick import QQuickItem, QQuickPaintedItem
from .window_region import WindowRegion, CaptureUnavailable

JOBS=queue.Queue(2)
REPLIES={}
TOKENS=itertools.count(1)
LOCK=threading.Lock()
THREAD=None
PADDING=76
ROOT_PID=os.getpid()

def overlap(a,b):
    return max(a[0],b[0])<min(a[2],b[2]) and max(a[1],b[1])<min(a[3],b[3])

def covers(a,b):
    return a[0]<=b[0] and a[1]<=b[1] and a[2]>=b[2] and a[3]>=b[3]

def box(rect):
    return rect.left,rect.top,rect.right,rect.bottom

class MonitorInfo(c.Structure):
    _fields_=[("size",w.DWORD),("screen",w.RECT),("work",w.RECT),("flags",w.DWORD)]

class Capture:
    def __init__(self):
        self.region=WindowRegion()
        u=c.WinDLL("user32",use_last_error=True)
        d=c.WinDLL("dwmapi",use_last_error=True)
        def bind(dll,name,result,*args):
            f=getattr(dll,name);f.restype=result;f.argtypes=args;return f
        self.callback=c.WINFUNCTYPE(w.BOOL,w.HWND,w.LPARAM)
        self.enum=bind(u,"EnumWindows",w.BOOL,self.callback,w.LPARAM)
        self.pid=bind(u,"GetWindowThreadProcessId",w.DWORD,w.HWND,c.POINTER(w.DWORD))
        self.cl=bind(u,"GetClassNameW",c.c_int,w.HWND,w.LPWSTR,c.c_int)
        self.style=bind(u,"GetWindowLongPtrW",c.c_ssize_t,w.HWND,c.c_int)
        self.monitor=bind(u,"MonitorFromWindow",w.HANDLE,w.HWND,w.DWORD)
        self.monitor_info=bind(u,"GetMonitorInfoW",w.BOOL,w.HANDLE,c.POINTER(MonitorInfo))
        self.get_affinity=bind(u,"GetWindowDisplayAffinity",w.BOOL,w.HWND,c.POINTER(w.DWORD))
        self.query_dwm=bind(d,"DwmGetWindowAttribute",w.LONG,w.HWND,w.DWORD,c.c_void_p,w.DWORD)
        self.client_to_screen=bind(u,"ClientToScreen",w.BOOL,w.HWND,c.POINTER(w.POINT))
        self.set_dpi=bind(u,"SetThreadDpiAwarenessContext",w.HANDLE,w.HANDLE)
        if not self.set_dpi(c.c_void_p(-4)):
            raise CaptureUnavailable("Could not choose per-monitor physical coordinates")

    def frame(self, hwnd, local, ratio):
        o=w.POINT(0,0)
        if not self.client_to_screen(hwnd,c.byref(o)):return None
        sw=MonitorInfo()
        sw.size=c.sizeof(sw)
        mon=self.monitor(hwnd,2)
        if not mon or not self.monitor_info(mon,c.byref(sw)):return None
        x,y,width,height=local
        exact=(o.x+x*ratio,o.y+y*ratio,o.x+(x+width)*ratio,o.y+(y+height)*ratio)
        margin=math.ceil(PADDING*ratio)
        roi=(max(sw.screen.left,math.floor(exact[0])-margin),max(sw.screen.top,math.floor(exact[1])-margin),
             min(sw.screen.right,math.ceil(exact[2])+margin),min(sw.screen.bottom,math.ceil(exact[3])+margin))
        if roi[2]<=roi[0] or roi[3]<=roi[1] or roi[2]-roi[0]>2400 or roi[3]-roi[1]>1600:return None
        under=[]
        @self.callback
        def inspect(h,_):
            pid=w.DWORD()
            self.pid(h,c.byref(pid))
            if pid.value==ROOT_PID or not self.region.is_visible(h) or self.region.is_minimized(h):return True
            closed=w.DWORD()
            if self.query_dwm(h,14,c.byref(closed),c.sizeof(closed))==0 and closed.value:return True
            bounds=w.RECT()
            try:
                if self.query_dwm(h,9,c.byref(bounds),c.sizeof(bounds))!=0:
                    raw=self.region.bounds(h)
                    bounds=w.RECT(*raw)
                if not overlap(box(bounds),roi):return True
                title=c.create_unicode_buffer(90)
                self.cl(h,title,90)
                style=self.style(h,-20)
                affinity=w.DWORD()
                protected=bool(self.get_affinity(h,c.byref(affinity)) and affinity.value)
                # First intersecting visible non-Dysland surface wins. Never select an
                # opaque window behind a partial, unknown layered, protected or shell surface.
                if covers(box(bounds),roi) and title.value not in (
                        "Progman","WorkerW","Shell_TrayWnd","Shell_SecondaryTrayWnd",
                        "Windows.UI.Core.CoreWindow","ApplicationFrameWindow",
                        "Windows.UI.Composition.DesktopWindowContentBridge",
                        "MultitaskingViewFrame") and not style&0x80000 and not protected:
                    under.append((h,self.region.bounds(h)))
            except (OSError,ValueError,CaptureUnavailable):
                pass
            return False
        self.enum(inspect,0)
        if not under:return None
        source,bounds=under[0]
        try: pixels=self.region.read(source,roi,expected_bounds=bounds)
        except (OSError,ValueError,CaptureUnavailable):return None
        ww,hh=roi[2]-roi[0],roi[3]-roi[1]
        return (pixels,ww,hh,(roi[0]-exact[0])/ratio,(roi[1]-exact[1])/ratio,ratio)

def loop():
    cap=None
    while True:
        key,seq,hwnd,local,ratio=JOBS.get()
        try:
            if cap is None:cap=Capture()
            frame=cap.frame(hwnd,local,ratio)
        except Exception:
            frame=None
        with LOCK: REPLIES[key]=(seq,time.monotonic(),frame)

class DesktopBackdrop(QQuickPaintedItem):
    changed=Signal()
    targetItemChanged=Signal()
    def __init__(self,parent=None):
        super().__init__(parent)
        self._target=None
        self._q=QImage()
        self._size=(1.0,1.0)
        self._origin=(0.0,0.0)
        self._key=next(TOKENS)
        self._seq=0
        self._sent_geometry=None
        self._frame_request=None
        self._waiting=False
        self._valid_at=0.
        self._timer=QTimer(self)
        self._timer.setInterval(112)
        self._timer.timeout.connect(self._tick)
        self._timer.start()
        self.destroyed.connect(lambda *_, k=self._key: DesktopBackdrop._forget(k))
    @staticmethod
    def _forget(key):
        with LOCK:REPLIES.pop(key,None)
    def _set(self,value):
        if value is not self._target:
            self._target=value
            self._valid_at=0.
            self._clear()
            self.targetItemChanged.emit()
    targetItem=Property(QQuickItem,lambda self:self._target,_set,notify=targetItemChanged)
    validBackdrop=Property(bool,lambda self:not self._q.isNull(),notify=changed)
    sampleWidth=Property(float,lambda self:self._size[0],notify=changed)
    sampleHeight=Property(float,lambda self:self._size[1],notify=changed)
    originX=Property(float,lambda self:self._origin[0],notify=changed)
    originY=Property(float,lambda self:self._origin[1],notify=changed)
    def _clear(self):
        if not self._q.isNull():
            self._q=QImage()
            self.update()
            self.changed.emit()
    def paint(self,painter):
        if not self._q.isNull():
            painter.drawImage(QRectF(0.,0.,self.width(),self.height()),self._q)
    def _tick(self):
        global THREAD
        target=self._target
        win=target.window() if target else None
        if sys.platform!='win32' or not win or not win.isVisible() or not target.isVisible() or target.opacity()<.02:
            self._clear()
            with LOCK:REPLIES.pop(self._key,None)
            self._waiting=False
            return
        point=target.mapToScene(QPointF())
        geom=(point.x(),point.y(),target.width(),target.height())
        request=(int(win.winId()),geom,float(win.devicePixelRatio()),win.x(),win.y())
        if min(geom[2:])<5 or not request[0]:
            self._clear();return
        with LOCK:r=REPLIES.pop(self._key,None)
        if r:
            reply_seq,stamp,frame=r
            self._waiting=False
            now=time.monotonic()
            compatible=(reply_seq==self._seq and self._sent_geometry==request and now-stamp<.28)
            if compatible and frame:
                data,ww,hh,ox,oy,ratio=frame
                self._q=QImage(data,ww,hh,ww*4,QImage.Format.Format_RGB32).copy()
                self._size=(ww/ratio,hh/ratio)
                self._origin=(ox,oy)
                self._valid_at=now
                self._frame_request=request
                self.update()
                self.changed.emit()
            elif compatible:
                self._clear()
        if self._frame_request!=request or time.monotonic()-self._valid_at>.34:
            self._clear()
        if self._waiting:return
        if THREAD is None:
            THREAD=threading.Thread(target=loop,daemon=True,name="Dysland local glass")
            THREAD.start()
        try:
            JOBS.put_nowait((self._key,self._seq+1,*request[:3]))
        except queue.Full:
            return
        self._seq+=1
        self._sent_geometry=request
        self._waiting=True

def register_glass():
    qmlRegisterType(DesktopBackdrop,"Dysland.Glass",1,0,"DesktopBackdrop")

