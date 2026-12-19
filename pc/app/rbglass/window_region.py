"""Explicit per-window Windows capture for local backdrop composition.

No desktop DC, CAPTUREBLT, WDA, or disk writes. PrintWindow asks the selected
window to render to a full-window RAM DIB; the caller gets only the ROI. A
successful call is not proof of a fresh or valid picture of arbitrary apps.
Use only from a supervised worker, not Qt's GUI/render thread: PrintWindow
is synchronous and has no Win32 timeout parameter.
"""
import ctypes as c
from ctypes import wintypes as w
from .roi_gdi import RegionCopy

PW_RENDERFULLCONTENT=2
# Sentinels can demonstrate untouched buffers. This does not classify black.
_SENTINEL_0=b"\x3b\xcf\x75\x9b"
_SENTINEL_1=b"\x9d\x4a\xd2\x61"

class CaptureUnavailable(RuntimeError):pass

class WindowRegion:
    def __init__(self, *, max_window_pixels=8_388_608):
        self.gdi=RegionCopy()
        u=c.WinDLL("user32",use_last_error=True)
        def bind(n,out,*args):
            f=getattr(u,n);f.argtypes=args;f.restype=out;return f
        self.print_window=bind("PrintWindow",w.BOOL,w.HWND,w.HDC,w.UINT)
        self.window_rect=bind("GetWindowRect",w.BOOL,w.HWND,c.POINTER(w.RECT))
        self.is_window=bind("IsWindow",w.BOOL,w.HWND)
        self.is_visible=bind("IsWindowVisible",w.BOOL,w.HWND)
        self.is_minimized=bind("IsIconic",w.BOOL,w.HWND)
        self.limit=max_window_pixels
    def bounds(self, hwnd):
        r=w.RECT()
        if not hwnd or not self.window_rect(hwnd,c.byref(r)):
            raise CaptureUnavailable("window bounds unavailable")
        return r.left,r.top,r.right,r.bottom
    def read(self, hwnd, box, *, expected_bounds):
        """BGRX of half-open ROI screen coords (l,t,r,b), proven covered by one HWND.

        Caller must select that exact permitted HWND and verify its coverage
        of the entire optical footprint (including shader sampling margin).
        Pass the bounds from that coverage decision; reads fail on bounds change.
        Borderless opaque windows are proven by the fixture, not arbitrary apps.
        """
        if not self.is_window(hwnd) or not self.is_visible(hwnd) or self.is_minimized(hwnd):
            raise CaptureUnavailable("source window is absent, invisible or minimized")
        l,t,r,b=self.bounds(hwnd)
        if (l,t,r,b)!=tuple(expected_bounds):raise CaptureUnavailable("source bounds changed")
        x,y,x2,y2=box
        width,height=r-l,b-t
        if not(l<=x<x2<=r and t<=y<y2<=b):raise CaptureUnavailable("ROI not fully covered")
        if width*height>self.limit:raise CaptureUnavailable("window backing buffer too large")
        with self.gdi.ram_bitmap(width,height) as (dc,ptr):
            view=(c.c_ubyte*(width*height*4)).from_address(ptr.value)
            start=((y-t)*width+x-l)*4
            stride=width*4
            row_size=(x2-x)*4
            def result():
                return b"".join(bytes(view[p:p+row_size]) for p in range(start,start+(y2-y)*stride,stride))
            # Seed only the requested rectangle. A second seed is used only if the
            # rendered BGR resembles the first sentinel, preserving valid solid colors.
            def render(sentinel):
                line=sentinel*(x2-x)
                for pos in range(start,start+(y2-y)*stride,stride):
                    c.memmove(ptr.value+pos,line,row_size)
                if not self.print_window(hwnd,dc,PW_RENDERFULLCONTENT) or not self.gdi.GdiFlush():
                    raise CaptureUnavailable("PrintWindow failed")
                pixels=result()
                if self.bounds(hwnd)!=(l,t,r,b):raise CaptureUnavailable("source moved during read")
                return pixels
            def sentinel_seen(p,s):
                # Catch partial or wholly untouched ROI; fourth byte is unspecified by GDI.
                return any(p[i:i+3]==s[:3] for i in range(0,len(p),4))
            pixels=render(_SENTINEL_0)
            if sentinel_seen(pixels,_SENTINEL_0):
                alt=render(_SENTINEL_1)
                if any(pixels[i:i+3]==_SENTINEL_0[:3] and alt[i:i+3]==_SENTINEL_1[:3]
                       for i in range(0,len(pixels),4)):
                    raise CaptureUnavailable("PrintWindow left ROI pixels unpainted")
                pixels=alt
            return pixels


