"""Windows host boundary for an explicitly enrolled extended virtual output."""
from __future__ import annotations
from dataclasses import dataclass
from stream_profile import valid_dimensions
from frame_unavailable import NoFreshFrame
import ctypes as c
from ctypes import wintypes as w
import time
from display_inventory import Luid, current_paths, enrolled_extended_target, INDIRECT_VIRTUAL
from display_provider import FrameGeometry

class DeviceHeader(c.Structure):
    _fields_=[('kind',c.c_int),('size',w.UINT),('adapter',Luid),('display_id',w.UINT)]
class SourceName(c.Structure):
    _fields_=[('header',DeviceHeader),('name',w.WCHAR*32)]
class TargetName(c.Structure):
    _fields_=[('header',DeviceHeader),('flags',w.DWORD),('technology',c.c_int),('vendor',w.WORD),
              ('product',w.WORD),('connector',w.UINT),('friendly',w.WCHAR*64),('path',w.WCHAR*128)]

def target_device_path(target):
    hi,lo,idx=target
    record=TargetName()
    record.header=DeviceHeader(2,c.sizeof(TargetName),Luid(lo,hi),idx)
    f=c.WinDLL('user32').DisplayConfigGetDeviceInfo
    f.argtypes=(c.POINTER(DeviceHeader),);f.restype=w.LONG
    result=f(c.cast(c.byref(record),c.POINTER(DeviceHeader)))
    if result or not record.path:
        raise OSError(f'Query target device path error={result}')
    return record.path

def gdi_source_name(source):
    """Metadata only; never used to infer what the user meant to enroll."""
    hi,lo,idx=source
    record=SourceName()
    record.header=DeviceHeader(1,c.sizeof(SourceName),Luid(lo,hi),idx)
    f=c.WinDLL('user32').DisplayConfigGetDeviceInfo
    f.argtypes=(c.POINTER(DeviceHeader),);f.restype=w.LONG
    result=f(c.cast(c.byref(record),c.POINTER(DeviceHeader)))
    if result or not record.name:
        raise OSError(f'DisplayConfigGetDeviceInfo error={result}')
    return record.name

@dataclass(frozen=True)
class Enrolled:
    target:tuple[int,int,int]
    source:tuple[int,int,int]
    name:str
    target_path:str
    geometry:FrameGeometry
    until:float
    mode:tuple|None=None
    allow_amyuni:bool=False

def eligible_display(rows,target,allow_amyuni=False):
    if allow_amyuni:
        from amyuni_provenance import select_amyuni
        row=select_amyuni(rows)
        return row if row and row.target==target else None
    return enrolled_extended_target(rows,target)

class BoundDisplaySource:
    """Keep virtual output enrollment bound to one source, mode and session.

    acquisition factory is injected by the signed virtual-display provider.
    Its frame method consumes only the enrolled source, never a display index
    or current physical desktop. The no-capture status runner has no factory.
    """
    def __init__(self,target, geometry, factory, *, user_confirmed=False, paths=current_paths, source_name=gdi_source_name,target_name=target_device_path,
                 clock=time.monotonic, duration=60, allow_amyuni=False):
        if not user_confirmed or not callable(factory):
            raise PermissionError('Explicit consent and a virtual-frame backend are required')
        if not isinstance(target,tuple) or len(target)!=3 or not all(type(n) is int for n in target):
            raise ValueError('An exact virtual target must be enrolled')
        if not isinstance(geometry,FrameGeometry) or type(geometry.width) is not int or type(geometry.height) is not int or not (
            valid_dimensions(geometry.width,geometry.height)):
            raise ValueError('Invalid NV12 mode')
        if duration is None and not allow_amyuni:
            raise PermissionError("An unlimited lease requires exact Amyuni enrollment")
        if duration is not None and not 5<=duration<=300:
            raise ValueError('Invalid test lease duration')
        self._paths=paths; self._name=source_name; self._target_name=target_name; self._clock=clock
        row=eligible_display(paths(),target,allow_amyuni)
        if row is None:
            raise PermissionError('Target absent, inactive, physical, duplicated or cloned')
        if row.mode is None and paths is current_paths:
            raise PermissionError('No same-query source mode identity')
        self.geometry=geometry
        self.binding=Enrolled(row.target,row.source,source_name(row.source),target_name(row.target),geometry,(float("inf") if duration is None else clock()+duration),row.mode,allow_amyuni)
        self._closed=False
        self._provider=factory(self.binding)
        if self._provider.geometry!=geometry:
            self.close()
            raise ValueError('Provider returned a different geometry')

    def still_valid(self):
        if self._closed or self._clock()>=self.binding.until:
            return False
        for retry in range(3 if self.binding.allow_amyuni else 1):
            try:
                rows=self._paths()
                matches=[r for r in rows if r.target==self.binding.target]
                if (len(matches)!=1 or not matches[0].available or matches[0].source!=self.binding.source
                    or (matches[0].mode is not None and matches[0].mode!=self.binding.mode)
                    or sum(r.source==self.binding.source for r in rows)!=1):
                    return False  # positive disconnect, source/mode change, or clone
                row=eligible_display(rows,self.binding.target,self.binding.allow_amyuni)
                return bool(row and row.source==self.binding.source and row.mode==self.binding.mode and
                            self._name(row.source)==self.binding.name and
                            self._target_name(row.target)==self.binding.target_path)
            except (OSError,ValueError):
                pass  # only a failing Windows query may retry; revocation above is final
            if retry<2 and self.binding.allow_amyuni:
                time.sleep(.035*(retry+1))
        return False

    def still_valid_with_orientation(self,orientation):
        if self._closed or self._clock()>=self.binding.until:
            return False
        return orientation.stable_binding(self.binding)

    def frame_nv12(self,index):
        if type(index) is not int or not 0<=index<2**31:
            raise ValueError('Invalid sequence')
        if not self.still_valid() or self._provider.geometry!=self.geometry:
            self.close()
            raise PermissionError('Enrolled display disappeared, changed mode or lease expired')
        try:
            data=self._provider.frame_nv12(index)
            if type(data) is not bytes or len(data)!=self.geometry.width*self.geometry.height*3//2:
                raise ValueError('Invalid provider frame')
            if not self.still_valid() or self._provider.geometry!=self.geometry:
                raise PermissionError('Display changed during acquisition; frame dropped')
            return data
        except NoFreshFrame:
            if not self.still_valid():
                self.close()
                raise PermissionError("Display changed while awaiting DXGI update")
            raise
        except (ValueError,OSError):
            self.close()
            raise

    @property
    def gdi_shared_mapping(self):
        return getattr(self._provider,"gdi_shared_mapping",None)

    @property
    def last_frame_timing(self):
        return getattr(self._provider,"last_frame_timing",{})

    def close(self):
        if not self._closed:
            self._closed=True
            self._provider.close()
    def __enter__(self):return self
    def __exit__(self,*exc): self.close()

def status(topology=current_paths):
    rows=topology()
    active=sum(bool(r.available and r.technology==INDIRECT_VIRTUAL) for r in rows)
    amyuni=False
    if topology is current_paths:
        from amyuni_provenance import select_amyuni
        amyuni=bool(select_amyuni(rows))
    return dict(active_display_paths=len(rows),active_indirect_virtual=active,
                state='capture_provider_not_attached' if active or amyuni else 'no_virtual_display', active_amyuni_approved=amyuni,
                pairing_available=False,
                windows_host_module=True, capture_backend_attached=False, remote_peer_bound=False,
                extended_monitor_running=False, capture_calls=0, input_calls=0)
