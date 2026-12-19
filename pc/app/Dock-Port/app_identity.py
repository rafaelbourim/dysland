"""Read only the app identity for a known HWND; never read relaunch properties."""
import ctypes as c
from ctypes import wintypes as w
from uuid import UUID

class Guid(c.Structure):
    _fields_ = [('bytes', c.c_ubyte * 16)]
class Key(c.Structure):
    _fields_ = [('fmtid', Guid), ('pid', w.DWORD)]
class Variant(c.Structure):
    # PROPVARIANT has an 8-byte header plus a union sized for CA* (count + pointer).
    _fields_ = [('vt', w.USHORT), ('reserved', w.USHORT * 3), ('data', c.c_void_p * 2)]

def guid(value):
    return Guid((c.c_ubyte * 16).from_buffer_copy(UUID(value).bytes_le))

PROPERTY = Key(guid('9f4c2855-9f79-4b39-a8d0-e1d42de1d5f3'), 5)
IID = guid('886d8eeb-8cf2-4446-8d02-cdba1dbdcf99')
HRESULT = c.c_long
shell = c.WinDLL('shell32')
ole = c.WinDLL('ole32')
kernel = c.WinDLL('kernel32')

def declare(dll, name, ret, *types):
    function = getattr(dll, name)
    function.restype = ret
    function.argtypes = types
    return function

get_store = declare(shell, 'SHGetPropertyStoreForWindow', HRESULT, w.HWND, c.POINTER(Guid), c.POINTER(c.c_void_p))
clear = declare(ole, 'PropVariantClear', HRESULT, c.POINTER(Variant))
open_process = declare(kernel, 'OpenProcess', w.HANDLE, w.DWORD, w.BOOL, w.DWORD)
close = declare(kernel, 'CloseHandle', w.BOOL, w.HANDLE)
process_id = declare(kernel, 'GetApplicationUserModelId', w.LONG, w.HANDLE, c.POINTER(w.UINT), w.LPWSTR)

def method(store, index, ret, *types):
    table = c.cast(store, c.POINTER(c.POINTER(c.c_void_p)))[0]
    return c.WINFUNCTYPE(ret, c.c_void_p, *types)(table[index])

def window_app_id(hwnd):
    store = c.c_void_p()
    if get_store(hwnd, c.byref(IID), c.byref(store)) < 0 or not store:
        return ''
    value = Variant()
    try:
        getter = method(store, 5, HRESULT, c.POINTER(Key), c.POINTER(Variant))
        if getter(store, c.byref(PROPERTY), c.byref(value)) >= 0 and value.vt == 31 and value.data[0]:
            return c.wstring_at(value.data[0])
        return ''
    finally:
        clear(c.byref(value))
        method(store, 2, w.ULONG)(store)

def native_app_id(hwnd, pid):
    identity = window_app_id(hwnd)
    if identity:
        return identity
    handle = open_process(0x1000, False, pid)
    if not handle:
        return ''
    try:
        count = w.UINT(129)
        data = c.create_unicode_buffer(count.value)
        return data.value if not process_id(handle, c.byref(count), data) else ''
    finally:
        close(handle)
