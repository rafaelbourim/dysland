"""Read-only Windows battery and local link-state projections."""
import ctypes as c
from ctypes import wintypes as t
from PySide6.QtNetwork import QNetworkInterface as Net


class SystemPower(c.Structure):
    _fields_ = [(name,t.BYTE) for name in ("ac","flags","percent","reserved")] + [
        ("seconds",t.DWORD), ("full_seconds",t.DWORD)]


def decode_power(flags, level, ac):
    if flags == 255 or flags & 128 or not 0 <= level <= 100:
        return -1, False, False
    return level, bool(flags & 8), ac == 1


def battery():
    try:
        read = c.WinDLL("kernel32",use_last_error=True).GetSystemPowerStatus
    except (AttributeError, OSError):
        return -1, False, False
    read.argtypes,read.restype = (c.POINTER(SystemPower),),t.BOOL
    state=SystemPower()
    if not read(c.byref(state)):
        return -1, False, False
    return decode_power(state.flags,state.percent,state.ac)


def network():
    flags = Net.InterfaceFlag
    kinds = Net.InterfaceType
    found = set()
    wifi = False
    for interface in Net.allInterfaces():
        kind = interface.type()
        if interface.flags() & flags.IsLoopBack:
            continue
        if kind == kinds.Wifi:
            wifi = True
        if kind in (kinds.Wifi,kinds.Ethernet) and interface.flags() & flags.IsUp and interface.flags() & flags.IsRunning:
            found.add(kind)
    if kinds.Wifi in found and kinds.Ethernet in found:
        return "wired", "Cabo e Wi-Fi ativos"
    if kinds.Wifi in found:
        return "wifi", "Wi-Fi ativo"
    if kinds.Ethernet in found:
        return "wired", "Cabo ativo"
    return ("wifi-off" if wifi else "offline"), "Nenhum cabo ou Wi-Fi ativo"
