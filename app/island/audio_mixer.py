"""Endpoint mixer for the local Windows candidate. Only session volume, never device volume."""
from __future__ import annotations
import ctypes as c
from ctypes import wintypes as w
from contextlib import contextmanager, ExitStack
from dataclasses import dataclass
from math import isfinite
from pathlib import PureWindowsPath
from threading import get_ident
from uuid import UUID

@dataclass(frozen=True)
class Session:
    key: tuple[str, str]
    name: str
    volume: float
    muted: bool
    pid: int = 0

@dataclass(frozen=True)
class AudioOutput:
    key: str
    name: str
    default: bool = False

class _PropertyKey(c.Structure):
    _fields_ = [('fmtid', c.c_ubyte * 16), ('pid', w.DWORD)]

class _PropertyPayload(c.Union):
    _fields_ = [('string', c.c_void_p), ('sizing', c.c_void_p * 2)]

class _PropVariant(c.Structure):
    _anonymous_ = ('data',)
    _fields_ = [('vt', w.WORD), ('r1', w.WORD), ('r2', w.WORD), ('r3', w.WORD), ('data', _PropertyPayload)]

def valid_volume(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool) and isfinite(value) and 0 <= value <= 1

class WindowsMixer:
    def __init__(self, writable=False, allowed_pid=None):
        self.writable = writable
        self._allowed_pid = allowed_pid

    @contextmanager
    def _sessions(self, output=None):
        with _COM() as api:
            # eRender, eMultimedia. Explicitly target the current multimedia output.
            with api.create() as enumerator, api.device(enumerator, output) as device:
                if api.value(device, 6, w.DWORD) != 1:
                    raise OSError('Output no longer active')
                endpoint = api.string(device, 5)
                iid = api.guid('77AA99A0-1BD6-484F-8BC7-2C654C9A9B6F')
                with api.out(device, 3, (c.c_void_p, w.DWORD, c.c_void_p), c.byref(iid), 23, None) as mgr:
                    with api.out(mgr, 5, ()) as enum:
                        count = api.value(enum, 3, c.c_int)
                        with ExitStack() as stack:
                            rows = []
                            for i in range(max(0, count)):
                                try:
                                    ctrl = stack.enter_context(api.out(enum, 4, (c.c_int,), i))
                                    session = stack.enter_context(api.query(ctrl, 'BFB7FF88-7239-4FC9-8FA2-07C950BE9C6D'))
                                    if api.value(session, 3, c.c_int) == 2 or api.call(session, 15, ()) == 0:
                                        continue
                                    pid = api.value(session, 14, w.DWORD)
                                    if not pid:
                                        continue
                                    ident = api.string(session, 13)
                                    if not ident:
                                        continue
                                    vol = stack.enter_context(api.query(ctrl, '87CE5498-68D6-44E5-9215-6DA47EF883D8'))
                                    volume = api.value(vol, 4, c.c_float)
                                    if not valid_volume(volume):
                                        continue
                                    muted = bool(api.value(vol, 6, w.BOOL))
                                    rows.append((Session((endpoint, ident), api.process_name(pid), volume, muted, pid), vol))
                                except OSError:
                                    # Sessions may close between enumeration and access.
                                    continue
                            yield api, rows

    def outputs(self):
        return self._devices(0)

    def inputs_metadata(self):
        # eCapture metadata only. No IAudioClient initialization or stream creation.
        return self._devices(1)

    def _devices(self, flow):
        with _COM() as api, api.create() as enum:
            try:
                with api.out(enum, 4, (c.c_int,c.c_int), flow,1) as device:
                    default_id = api.string(device, 5)
            except OSError:
                default_id = ''
            rows = []
            with api.out(enum, 3, (c.c_int, w.DWORD), flow, 1) as coll:
                for i in range(api.value(coll, 3, w.UINT)):
                    try:
                        with api.out(coll, 4, (w.UINT,), i) as device:
                            key = api.string(device, 5)
                            if key:
                                rows.append(AudioOutput(key, api.friendly_name(device), key==default_id))
                    except OSError:
                        continue
            return rows

    def list(self, output=None):
        with self._sessions(output) as (_, rows):
            return [row for row, _ in rows]

    def change(self, key, field, value, output=None):
        if not self.writable or field not in ('volume', 'muted'):
            return False
        if not (valid_volume(value) if field == 'volume' else isinstance(value, bool)):
            return False
        with self._sessions(output) as (api, rows):
            matches = [ptr for row, ptr in rows if row.key == key and (self._allowed_pid is None or row.pid == self._allowed_pid)]
            if len(matches) != 1:
                return False
            if field == 'volume':
                ret = api.call(matches[0], 3, (c.c_float, c.c_void_p), value, None)
            else:
                ret = api.call(matches[0], 5, (w.BOOL, c.c_void_p), value, None)
            api.check(ret)
            return True

class _COM:
    @staticmethod
    def guid(value):
        return (c.c_ubyte * 16).from_buffer_copy(UUID(value).bytes_le)

    @staticmethod
    def check(result):
        if result < 0:
            raise OSError('Core Audio HRESULT %08X' % (result & 0xffffffff))
        return result

    def __enter__(self):
        self.ole = c.WinDLL('ole32')
        self.alive = None
        self.ole.CoInitializeEx.argtypes = (c.c_void_p, w.DWORD)
        result = self.ole.CoInitializeEx(None, 2)
        if result != -2147417850:  # Thread already has an apartment of another type.
            self.check(result)
            self.alive = get_ident()
        self.ole.CoTaskMemFree.argtypes = (c.c_void_p,)
        self.ole.CoTaskMemFree.restype = None
        return self

    def __exit__(self, *exc):
        if self.alive == get_ident():
            self.ole.CoUninitialize()

    @staticmethod
    def call(ptr, index, signature, *args, return_type=c.c_long):
        table = c.cast(ptr, c.POINTER(c.POINTER(c.c_void_p))).contents
        return c.WINFUNCTYPE(return_type, c.c_void_p, *signature)(table[index])(ptr, *args)

    @contextmanager
    def create(self):
        clsid = self.guid('BCDE0395-E52F-467C-8E3D-C4579291692E')
        iid = self.guid('A95664D2-9614-4F35-A746-DE8DB63617E6')
        value = c.c_void_p()
        self.ole.CoCreateInstance.argtypes = (c.c_void_p,c.c_void_p,w.DWORD,c.c_void_p,c.POINTER(c.c_void_p))
        self.check(self.ole.CoCreateInstance(c.byref(clsid), None, 23, c.byref(iid), c.byref(value)))
        if not value:
            raise OSError('No Windows audio enumerator')
        try:
            yield value
        finally:
            self.call(value, 2, (), return_type=w.ULONG)

    @contextmanager
    def out(self, ptr, method, sig, *args):
        value = self.value(ptr, method, c.c_void_p, sig, *args)
        if not value:
            raise OSError('Empty Core Audio handle')
        try:
            yield value
        finally:
            self.call(value, 2, (), return_type=w.ULONG)

    def device(self, enumerator, output):
        return self.out(enumerator, 4, (c.c_int, c.c_int), 0, 1) if output is None else self.out(
            enumerator, 5, (w.LPCWSTR,), output)

    def friendly_name(self, device):
        # PKEY_Device_FriendlyName {a45c254e-df1c-4efd-8020-67d146a850e0}, PID 14.
        key = _PropertyKey(self.guid('A45C254E-DF1C-4EFD-8020-67D146A850E0'), 14)
        result = _PropVariant()
        self.ole.PropVariantClear.argtypes = (c.POINTER(_PropVariant),)
        try:
            with self.out(device, 4, (w.DWORD,), 0) as props:
                self.check(self.call(props, 5, (c.POINTER(_PropertyKey), c.POINTER(_PropVariant)),
                                     c.byref(key), c.byref(result)))
                if result.vt == 31 and result.string:
                    return c.wstring_at(result.string) or 'Sa\u00edda de \u00e1udio'
        except OSError:
            pass
        finally:
            self.ole.PropVariantClear(c.byref(result))
        return 'Sa\u00edda de \u00e1udio'

    def query(self, ptr, iid):
        identifier = self.guid(iid)
        return self.out(ptr, 0, (c.c_void_p,), c.byref(identifier))

    def value(self, ptr, method, kind, sig=(), *args):
        value = kind()
        self.check(self.call(ptr, method, (*sig, c.POINTER(kind)), *args, c.byref(value)))
        return value.value

    def string(self, ptr, index):
        value = self.value(ptr, index, c.c_void_p)
        if not value:
            return ''
        try:
            return c.wstring_at(value)
        finally:
            self.ole.CoTaskMemFree(value)

    @staticmethod
    def process_name(pid):
        kernel = c.WinDLL('kernel32')
        kernel.OpenProcess.argtypes = (w.DWORD, w.BOOL, w.DWORD)
        kernel.OpenProcess.restype = w.HANDLE
        kernel.QueryFullProcessImageNameW.argtypes = (w.HANDLE, w.DWORD, w.LPWSTR, c.POINTER(w.DWORD))
        kernel.CloseHandle.argtypes = (w.HANDLE,)
        proc = kernel.OpenProcess(0x1000, False, pid)
        if proc:
            try:
                size = w.DWORD(1024)
                path = c.create_unicode_buffer(size.value)
                if kernel.QueryFullProcessImageNameW(proc, 0, path, c.byref(size)):
                    return PureWindowsPath(path.value).stem
            finally:
                kernel.CloseHandle(proc)
        return 'Aplicativo'
