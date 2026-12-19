"""In-memory ROI copy. Does not obtain display/window handles, use WDA, or save captures."""
import ctypes as c
from ctypes import wintypes as w
from contextlib import contextmanager
class Header(c.Structure):
    _fields_=[("size",w.DWORD),("width",w.LONG),("height",w.LONG),("planes",w.WORD),
              ("bits",w.WORD),("compression",w.DWORD),("bytes",w.DWORD),("dpi_x",w.LONG),
              ("dpi_y",w.LONG),("colors",w.DWORD),("important",w.DWORD)]

class RegionCopy:
    def __init__(self):
        dll=c.WinDLL("gdi32",use_last_error=True)
        def bind(name,out,*args):
            f=getattr(dll,name);f.argtypes=args;f.restype=out;setattr(self,name,f)
        bind("CreateCompatibleDC",w.HDC,w.HDC)
        bind("CreateDIBSection",w.HBITMAP,w.HDC,c.POINTER(Header),w.UINT,
             c.POINTER(c.c_void_p),w.HANDLE,w.DWORD)
        bind("SelectObject",w.HGDIOBJ,w.HDC,w.HGDIOBJ)
        bind("DeleteObject",w.BOOL,w.HGDIOBJ)
        bind("DeleteDC",w.BOOL,w.HDC)
        bind("GdiFlush",w.BOOL)
        bind("BitBlt",w.BOOL,w.HDC,c.c_int,c.c_int,c.c_int,c.c_int,w.HDC,c.c_int,c.c_int,w.DWORD)
    @contextmanager
    def ram_bitmap(self,width,height):
        size=width*height*4
        if min(width,height)<1 or size>32*1024*1024:raise ValueError("Bad dimensions")
        dc=self.CreateCompatibleDC(None)
        if not dc:raise c.WinError(c.get_last_error())
        bitmap=previous=None
        try:
            header=Header(c.sizeof(Header),width,-height,1,32,0,size,0,0,0,0)
            address=c.c_void_p()
            bitmap=self.CreateDIBSection(dc,c.byref(header),0,c.byref(address),None,0)
            if not bitmap or not address.value:raise c.WinError(c.get_last_error())
            previous=self.SelectObject(dc,bitmap)
            if not previous or previous==c.c_void_p(-1).value:
                previous=None;raise c.WinError(c.get_last_error())
            yield dc,address
        finally:
            if previous:self.SelectObject(dc,previous)
            if bitmap:self.DeleteObject(bitmap)
            self.DeleteDC(dc)
    def read_hdc_region(self, source, sw, sh, x, y, width, height):
        if not source or min(x,y)<0 or min(width,height)<1 or x+width>sw or y+height>sh:
            raise ValueError("ROI outside known source extent")
        with self.ram_bitmap(width,height) as (dc,address):
            if not self.BitBlt(dc,0,0,width,height,source,x,y,0x00cc0020): # SRCCOPY only
                raise c.WinError(c.get_last_error())
            if not self.GdiFlush():raise c.WinError(c.get_last_error())
            return c.string_at(address,width*height*4)

