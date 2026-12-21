"""Change only the exactly enrolled Amyuni display, with pre/post topology verification."""
from dataclasses import dataclass
from enum import Enum
from ctypes import wintypes as w
import ctypes as c
import re,struct,time
from display_inventory import current_paths
from amyuni_provenance import select_amyuni
from windows_monitor_module import gdi_source_name,target_device_path

SHAPES={0:(1920,1200,0),1:(1200,1920,1)}
DM_FIELDS=72
DM_POSITION=0x20
DM_ORIENTATION=0x80
DM_WIDTH=0x80000
DM_HEIGHT=0x100000
DEVMODE_BYTES=220

class ProofReason(Enum):
    OK = "ok"
    AUTH = "authorization_revoked"
    BINDING = "capture_binding_mismatch"
    TARGET = "exact_target_mismatch"
    TOPOLOGY = "non_target_topology_changed"
    MODE = "qdc_mode_changed"
    DEVMODE = "devmode_mismatch_or_unavailable"
    QUERY = "display_query_failed"


class RotationRefused(OSError):
    """A rejected request for which the exact preceding topology remains intact."""

def overlaps(a,b):
    aw,ah,_,ax,ay,*_=a
    bw,bh,_,bx,by,*_=b
    return ax<bx+bw and ax+aw>bx and ay<by+bh and ay+ah>by

def _other(rows,target):
    return tuple(sorted((row.source,row.target,row.available,row.technology,row.mode) for row in rows if row.target!=target))

def _mode_header():
    dm=c.create_string_buffer(DEVMODE_BYTES)
    struct.pack_into("<H",dm,68,DEVMODE_BYTES)
    return dm

class GdiModes:
    def __init__(self):
        u=c.WinDLL("user32",use_last_error=True)
        self.enum=u.EnumDisplaySettingsExW
        self.enum.argtypes=(w.LPCWSTR,w.DWORD,c.c_void_p,w.DWORD);self.enum.restype=w.BOOL
        self.change=u.ChangeDisplaySettingsExW
        self.change.argtypes=(w.LPCWSTR,c.c_void_p,w.HWND,w.DWORD,c.c_void_p);self.change.restype=w.LONG
    def read(self,name):
        dm=_mode_header()
        if not self.enum(name,0xffffffff,dm,0):raise OSError("Não foi possível ler o modo Amyuni")
        return dm.raw
    def apply(self,name,blob,*,check_only=False):
        if len(blob)!=DEVMODE_BYTES or not re.fullmatch(r"\\\\\.\\DISPLAY\d+",name,re.I):
            raise PermissionError("Alvo GDI inválido")
        dm=c.create_string_buffer(blob,DEVMODE_BYTES)
        rc=self.change(name,dm,None,2 if check_only else 0,None)
        if rc:raise OSError("Windows recusou o modo Amyuni",rc)

def _mode_variant(value,width,height,orientation,x,y):
    data=bytearray(value)
    struct.pack_into("<IiiI",data,72,DM_POSITION|DM_ORIENTATION|DM_WIDTH|DM_HEIGHT,x,y,orientation)
    struct.pack_into("<II",data,172,width,height)
    return bytes(data)

class OrientationSession:
    def __init__(self, target, *, paths=current_paths, choose=select_amyuni, gdi=gdi_source_name,
                 name_of=target_device_path, api=None, allowed=lambda:True, delay=time.sleep):
        self.paths,self.choose,self.gdi,self.name_of,self.allowed,self.delay=paths,choose,gdi,name_of,allowed,delay
        self.target=target
        rows=paths()
        row=choose(rows)
        if not row or row.target!=target or row.mode is None:
            raise PermissionError("O monitor virtual aprovado mudou")
        self.source=row.source
        self.path=name_of(row.target)
        self.name=gdi(row.source)
        self.others=_other(rows,target)
        self.original=self.expected=row.mode
        self.api=api or GdiModes()
        self.original_native=self.api.read(self.name)
        self._verify_native(row.mode,self.original_native)
        self.changed=False

    def _verify_native(self,mode,blob=None):
        native=blob if blob is not None else self.api.read(self.name)
        x,y,rot=struct.unpack_from("<iiI",native,76)
        width,height=struct.unpack_from("<II",native,172)
        if (width,height,x,y,rot+1)!=(mode[0],mode[1],mode[3],mode[4],mode[5]):
            raise PermissionError("DEVMODE não confirma as dimensões, posição e rotação lógicas")

    def snapshot(self):
        rows=self.paths()
        row=self.choose(rows)
        if (not row or row.target!=self.target or row.source!=self.source or row.mode is None
            or self.name_of(row.target)!=self.path or self.gdi(row.source)!=self.name
            or _other(rows,self.target)!=self.others):
            raise PermissionError("Identidade ou disposição dos demais monitores mudou")
        return row

    def _assert_unchanged(self):
        if not self.allowed():
            raise PermissionError("Sessão Windows bloqueada")
        row=self.snapshot()
        if row.mode!=self.expected:
            raise PermissionError("O modo do monitor já mudou fora do Dysland")
        self._verify_native(row.mode)
        return row

    def stable(self):
        try:return self._assert_unchanged().mode==self.expected
        except (OSError,ValueError):return False

    def proof_binding(self,b):
        if not (b.allow_amyuni and (self.target,self.source,self.path,self.name,self.expected)==
                (b.target,b.source,b.target_path,b.name,b.mode)):
            return ProofReason.BINDING
        try:
            if not self.allowed():
                return ProofReason.AUTH
            rows=self.paths()
            row=self.choose(rows)
            if (not row or row.target!=self.target or row.source!=self.source or row.mode is None
                or self.name_of(row.target)!=self.path or self.gdi(row.source)!=self.name):
                return ProofReason.TARGET
            if _other(rows,self.target)!=self.others:
                return ProofReason.TOPOLOGY
            if row.mode!=self.expected:
                return ProofReason.MODE
        except (OSError,ValueError):
            return ProofReason.QUERY
        try:
            self._verify_native(row.mode)
        except (OSError,ValueError):
            return ProofReason.DEVMODE
        return ProofReason.OK

    def stable_binding(self,b):
        reason=self.proof_binding(b)
        self.last_binding_reason=reason
        return reason is ProofReason.OK

    def _assert_clear(self,mode):
        for _,_,available,_,other in self.others:
            if available and (other is None or overlaps(mode,other)):
                raise PermissionError("A nova área virtual não pode sobrepor outro monitor")

    def placement(self,row,width,height,orientation):
        old_w,old_h,fmt,x,y,_,scale=row.mode
        def mode(at):return (width,height,fmt,*at,orientation+1,scale)
        candidates=[]
        # Keep the existing touching edge on the same physical side. Never shift a
        # physical screen or place the virtual on a new side to gain space.
        for _,_,available,_,neighbor in self.others:
            if not available or neighbor is None:continue
            nw,nh,_,nx,ny,*_=neighbor
            horizontal_contact=y<ny+nh and y+old_h>ny
            vertical_contact=x<nx+nw and x+old_w>nx
            if horizontal_contact and x+old_w==nx:candidates.append((x+old_w-width,y))
            if horizontal_contact and x==nx+nw:candidates.append((x,y))
            if vertical_contact and y+old_h==ny:candidates.append((x,y+old_h-height))
            if vertical_contact and y==ny+nh:candidates.append((x,y))
        candidates.append((x,y))
        for candidate in dict.fromkeys(candidates):
            try:
                changed=mode(candidate)
                self._assert_clear(changed)
                return changed
            except PermissionError:
                continue
        raise PermissionError("Área virtual não cabe sem sobrepor ou deslocar uma tela física")

    def _wait_mode(self,desired):
        for _ in range(10):
            row=self.snapshot()
            if row.mode == desired:
                self._verify_native(row.mode)
                return row
            if row.mode != self.expected:
                raise PermissionError("Modo inesperado após a troca; nenhuma captura aberta")
            self.delay(.08)
        raise OSError("Novo modo virtual não foi confirmado")

    def rotate(self,portrait):
        if type(portrait) is not int or portrait not in SHAPES:raise ValueError("Orientação inválida")
        row=self._assert_unchanged()
        width,height,orientation=SHAPES[portrait]
        # QueryDisplayConfig labels identity as 1, 90° as 2, unlike DEVMODE.
        try:
            desired=self.placement(row,width,height,orientation)
            if desired==row.mode:return row
            blob=_mode_variant(self.api.read(self.name),width,height,orientation,*desired[3:5])
            self.api.apply(self.name,blob,check_only=True)
            self._assert_unchanged()
            self.api.apply(self.name,blob)
        except OSError as error:
            # A rejected API request is recoverable only if source AND all topology
            # are freshly checked and still equal the exact last proven snapshot.
            self._assert_unchanged()
            raise RotationRefused(str(error)) from error
        new=self._wait_mode(desired)
        self.expected=new.mode
        self.changed=self.expected!=self.original
        return new

    def restore(self):
        if not self.changed:return False
        try:
            self._assert_unchanged()
            self._assert_clear(self.original)
            width,height,_,x,y,rotation,_=self.original
            blob=_mode_variant(self.original_native,width,height,rotation-1,x,y)
            self.api.apply(self.name,blob,check_only=True)
            self._assert_unchanged()
            self.api.apply(self.name,blob)
            self._wait_mode(self.original)
        except (OSError,ValueError):
            return False
        self.expected=self.original
        self.changed=False
        return True
