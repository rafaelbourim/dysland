"""Target-only GDI fallback. No primary/desktop DC fallback. Testable with a RAM source."""
import ctypes as c
from ctypes import wintypes as w
import re, time
from display_provider import FrameGeometry

class BitmapHeader(c.Structure):
    _fields_=[('size',w.DWORD),('width',w.LONG),('height',w.LONG),('planes',w.WORD),
              ('bits',w.WORD),('compression',w.DWORD),('size_image',w.DWORD),
              ('xppm',w.LONG),('yppm',w.LONG),('used',w.DWORD),('important',w.DWORD)]

class Gdi:
    def __init__(self):
        g=c.WinDLL('gdi32',use_last_error=True)
        def api(name,args,out):
            fn=getattr(g,name);fn.argtypes=args;fn.restype=out
            setattr(self,name,fn)
        api('CreateDCW',(w.LPCWSTR,w.LPCWSTR,w.LPCWSTR,c.c_void_p),w.HDC)
        api('CreateCompatibleDC',(w.HDC,),w.HDC)
        api('GetDeviceCaps',(w.HDC,c.c_int),c.c_int)
        api('CreateDIBSection',(w.HDC,c.POINTER(BitmapHeader),w.UINT,c.POINTER(c.c_void_p),w.HANDLE,w.DWORD),w.HBITMAP)
        api('SelectObject',(w.HDC,w.HGDIOBJ),w.HGDIOBJ)
        api('DeleteDC',(w.HDC,),w.BOOL)
        api('DeleteObject',(w.HGDIOBJ,),w.BOOL)
        api('BitBlt',(w.HDC,c.c_int,c.c_int,c.c_int,c.c_int,w.HDC,c.c_int,c.c_int,w.DWORD),w.BOOL)
        api('StretchBlt',(w.HDC,c.c_int,c.c_int,c.c_int,c.c_int,w.HDC,c.c_int,c.c_int,c.c_int,c.c_int,w.DWORD),w.BOOL)
        api('SetStretchBltMode',(w.HDC,c.c_int),c.c_int)
        api('SetBrushOrgEx',(w.HDC,c.c_int,c.c_int,c.c_void_p),w.BOOL)
        api('GdiFlush',(),w.BOOL)
    def open_source(self,name):
        # Microsoft documents direct display device DCs. Never pass NULL/desktop.
        if not re.fullmatch(r'\\\\\.\\DISPLAY[1-9][0-9]*',name):
            raise ValueError('Exact DISPLAY name required')
        return self.CreateDCW(name,None,None,None)
    def dimensions(self,dc):
        return self.GetDeviceCaps(dc,8), self.GetDeviceCaps(dc,10)

class CursorInfo(c.Structure):
    _fields_=[("size",w.DWORD),("flags",w.DWORD),("cursor",w.HICON),("point",w.POINT)]

class CursorIconInfo(c.Structure):
    _fields_=[("icon",w.BOOL),("hot_x",w.DWORD),("hot_y",w.DWORD),("mask",w.HBITMAP),("color",w.HBITMAP)]

class CursorBitmap(c.Structure):
    _fields_=[("kind",w.LONG),("width",w.LONG),("height",w.LONG),("stride",w.LONG),
              ("planes",w.WORD),("bpp",w.WORD),("data",c.c_void_p)]

def cursor_rectangle(point, native, output, info):
    px,py=point
    lx,ly,nw,nh=native
    if not (lx<=px<lx+nw and ly<=py<ly+nh):
        return None
    hot_x,hot_y,w,h=info
    sx,sy=output.width/nw,output.height/nh
    return (round((px-lx-hot_x)*sx),round((py-ly-hot_y)*sy),
            max(1,round(w*sx)),max(1,round(h*sy)))

class CursorOverlay:
    """Render Windows' current cursor into owned memory, never move or control it."""
    def __init__(self, gdi, origin, native_geometry, geometry):
        self.gdi=gdi
        self.native=(*origin,native_geometry.width,native_geometry.height)
        self.geometry=geometry
        self.cache=None
        user=c.WinDLL("user32")
        g=c.WinDLL("gdi32")
        def bind(lib,name,types,out):
            call=getattr(lib,name);call.argtypes=types;call.restype=out
            return call
        self.query=bind(user,"GetCursorInfo",(c.POINTER(CursorInfo),),w.BOOL)
        self.physical=bind(user,"GetPhysicalCursorPos",(c.POINTER(w.POINT),),w.BOOL)
        self.icon=bind(user,"GetIconInfo",(w.HICON,c.POINTER(CursorIconInfo)),w.BOOL)
        self.bitmap=bind(g,"GetObjectW",(w.HGDIOBJ,c.c_int,c.c_void_p),c.c_int)
        self.draw=bind(user,"DrawIconEx",(w.HDC,c.c_int,c.c_int,w.HICON,c.c_int,c.c_int,w.UINT,w.HBRUSH,w.UINT),w.BOOL)

    def icon_geometry(self, cursor):
        now=time.monotonic()
        if self.cache and self.cache[0]==cursor and now<self.cache[1]:
            return self.cache[2]
        icon=CursorIconInfo()
        if not self.icon(cursor,c.byref(icon)):
            return None
        try:
            bm=CursorBitmap()
            h=icon.color or icon.mask
            if not h or self.bitmap(h,c.sizeof(bm),c.byref(bm))!=c.sizeof(bm):
                return None
            width=bm.width; height=abs(bm.height)//(1 if icon.color else 2)
            if not (0<width<=512 and 0<height<=512 and icon.hot_x<width and icon.hot_y<height):
                return None
            value=(icon.hot_x,icon.hot_y,width,height)
            self.cache=(cursor,now+0.6,value)
            return value
        finally:
            if icon.mask:self.gdi.DeleteObject(icon.mask)
            if icon.color and icon.color!=icon.mask:self.gdi.DeleteObject(icon.color)

    def paint(self, dc):
        cursor=CursorInfo();cursor.size=c.sizeof(cursor)
        if not self.query(c.byref(cursor)) or not cursor.cursor or cursor.flags&3!=1:
            return
        location=w.POINT()
        if not self.physical(c.byref(location)):
            return
        point=(location.x,location.y)
        if cursor_rectangle(point,self.native,self.geometry,(0,0,1,1)) is None:
            return # do not use cursor shape from another desktop display
        info=self.icon_geometry(cursor.cursor)
        if not info:return
        x,y,width,height=cursor_rectangle(point,self.native,self.geometry,info)
        self.draw(dc,x,y,cursor.cursor,width,height,0,None,3)

class Dib:
    def __init__(self,g,geometry):
        self.g,self.geometry=g,geometry
        self.dc=g.CreateCompatibleDC(None);self.obj=self.previous=None;self.ptr=c.c_void_p()
        if not self.dc: raise OSError('RAM DIB DC unavailable')
        try:
            info=BitmapHeader(c.sizeof(BitmapHeader),geometry.width,-geometry.height,1,32)
            self.obj=g.CreateDIBSection(self.dc,c.byref(info),0,c.byref(self.ptr),None,0)
            if not self.obj or not self.ptr:raise OSError('RAM DIB unavailable')
            self.previous=g.SelectObject(self.dc,self.obj)
            if not self.previous or self.previous==c.c_void_p(-1).value:
                self.previous=None
                raise OSError('SelectObject failed')
        except BaseException:
            self.close();raise
    def get(self):
        return c.string_at(self.ptr,self.geometry.width*self.geometry.height*4)
    def close(self):
        if self.dc:
            if self.previous:self.g.SelectObject(self.dc,self.previous)
            self.g.DeleteDC(self.dc);self.dc=None
            if self.obj:self.g.DeleteObject(self.obj);self.obj=None

def bgra_to_nv12(data,width,height):
    if width<=0 or height<=0 or width%2 or height%2 or len(data)!=width*height*4:
        raise ValueError('Invalid BGRA dimensions')
    y=bytearray(width*height);uv=bytearray(width*height//2)
    k=0
    for row in range(0,height,2):
        for col in range(0,width,2):
            sr=sg=sb=0
            for p in (row*width+col,(row+1)*width+col):
                for q in (p,p+1):
                    j=q*4;b,g,r=data[j:j+3]
                    y[q]=((47*r+157*g+16*b+128)>>8)+16
                    sb+=b;sg+=g;sr+=r
            uv[k]=((-26*sr-86*sg+112*sb+512)>>10)+128
            uv[k+1]=((112*sr-102*sg-10*sb+512)>>10)+128
            k+=2
    return bytes(y+uv)

class GdiDisplayProvider:
    """Construct only via BoundDisplaySource after enrollment; test backend opens a RAM DC."""
    def __init__(self,binding,*,backend=None,native_geometry=None,converter_factory=None):
        if backend is None:
            # Also guard direct use of this class: the composition root must
            # construct Enrolled through a fresh BoundDisplaySource with consent.
            from windows_monitor_module import Enrolled, gdi_source_name, target_device_path, eligible_display
            from display_inventory import current_paths, enrolled_extended_target
            if type(binding) is not Enrolled:
                raise PermissionError('Verified desktop enrollment required')
            candidate=eligible_display(current_paths(),binding.target,binding.allow_amyuni)
            if not candidate or candidate.mode!=binding.mode or candidate.source!=binding.source or gdi_source_name(candidate.source)!=binding.name or target_device_path(candidate.target)!=binding.target_path:
                raise PermissionError('No approved independent virtual output found')

        self.geometry=binding.geometry
        self._native=native_geometry or self.geometry
        if not (self.geometry.width<=self._native.width<=3840 and self.geometry.height<=self._native.height<=2160 and
                self._native.width*self.geometry.height==self._native.height*self.geometry.width):
            raise ValueError('Capture mode must respect the native display aspect ratio')
        self._source=None;self._dib=None;self._converter=None;self._cursor=None
        self._g=backend or Gdi()
        if backend is None and binding.mode is not None:
            try:
                self._cursor=CursorOverlay(self._g,binding.mode[3:5],self._native,self.geometry)
            except (AttributeError,OSError):
                pass
        self._source=self._g.open_source(binding.name)
        if not self._source:raise OSError('Selected virtual display DC unavailable')
        try:
            if self._g.dimensions(self._source)!=(self._native.width,self._native.height):
                raise OSError('Selected DC does not match the fixed enrolled mode')
            self._dib=Dib(self._g,self.geometry)
            if (self._native.width,self._native.height)!=(self.geometry.width,self.geometry.height):
                # HALFTONE uses expensive CPU filtering; the owned target stays the same.
                # Configure the lightweight GDI COLORONCOLOR mode once for this DIB.
                if not self._g.SetStretchBltMode(self._dib.dc,3):
                    raise OSError('Selected DC scaling setup failed')
            if converter_factory:self._converter=converter_factory(self.geometry)
        except BaseException:
            self.close();raise
    def frame_nv12(self,index):
        if not self._source or not self._dib:raise OSError('Selected DC has been closed')
        width,height=self.geometry.width,self.geometry.height
        source_w,source_h=self._native.width,self._native.height
        if self._g.dimensions(self._source)!=(source_w,source_h):
            raise OSError('Selected DC mode changed')
        if (width,height)==(source_w,source_h):
            ok=self._g.BitBlt(self._dib.dc,0,0,width,height,self._source,0,0,0x00CC0020)
        else:
            ok=self._g.StretchBlt(self._dib.dc,0,0,width,height,self._source,0,0,source_w,source_h,0x00CC0020)
        if not ok: raise OSError('BitBlt failed for the selected DC')
        if self._cursor is not None:
            try:self._cursor.paint(self._dib.dc)
            except (OSError,ValueError):pass  # transient cursor errors do not stop the video
        if not self._g.GdiFlush():raise OSError('GdiFlush failed')
        pixels=self._dib.get()
        return self._converter.convert(pixels) if self._converter else bgra_to_nv12(pixels,width,height)
    def close(self):
        if self._dib:self._dib.close();self._dib=None
        if self._converter:self._converter.close();self._converter=None
        if self._source:self._g.DeleteDC(self._source);self._source=None
