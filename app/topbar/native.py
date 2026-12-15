"""Read-only Win32/DWM adapter. It does not reserve space or move other windows."""
import ctypes as ct
from ctypes import wintypes as wt
from dataclasses import dataclass
import os
import sys

from .geometry import Box, covers_bar, covers_monitor


@dataclass(frozen=True)
class Surface:
    monitor: int
    box: Box
    maximized: bool
    name: str = ""
    foreground: bool = False


@dataclass(frozen=True)
class BarState:
    app: str = ""
    covered: bool = False
    fullscreen: bool = False


def resolve_state(monitor_id, monitor, bar, windows, show_desktop=False):
    if not monitor or not bar or not monitor.valid or not bar.valid or show_desktop:
        return BarState()
    own = [w for w in windows if w.monitor == monitor_id]
    foreground = next((w for w in own if w.foreground), None)
    fullscreen = bool(foreground and not foreground.maximized
                      and covers_monitor(foreground.box, monitor))
    covered = any(w.maximized and covers_bar(w.box, bar) for w in own)
    return BarState(foreground.name if foreground else "", covered, fullscreen)


class WindowsState:
    def __init__(self):
        if sys.platform != "win32":
            raise RuntimeError("O adaptador de barra requer Windows.")
        user = ct.WinDLL("user32", use_last_error=True)
        dwm = ct.WinDLL("dwmapi", use_last_error=True)

        class MonitorInfo(ct.Structure):
            _fields_ = [("size", wt.DWORD), ("full", wt.RECT),
                        ("work", wt.RECT), ("flags", wt.DWORD)]

        class MonitorInfoEx(ct.Structure):
            _fields_ = MonitorInfo._fields_ + [("device", wt.WCHAR * 32)]

        self.monitor_info = MonitorInfo
        self.monitor_info_ex = MonitorInfoEx
        self.monitor_callback = ct.WINFUNCTYPE(wt.BOOL, wt.HMONITOR, wt.HDC, ct.POINTER(wt.RECT), wt.LPARAM)
        self.callback = ct.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)

        def fn(lib, name, result, *args):
            function = getattr(lib, name)
            function.restype = result
            function.argtypes = args
            return function

        self.enum = fn(user, "EnumWindows", wt.BOOL, self.callback, wt.LPARAM)
        self.foreground = fn(user, "GetForegroundWindow", wt.HWND)
        self.monitor_from = fn(user, "MonitorFromWindow", wt.HMONITOR, wt.HWND, wt.DWORD)
        self.monitor_get = fn(user, "GetMonitorInfoW", wt.BOOL, wt.HMONITOR, ct.POINTER(MonitorInfo))
        self.enum_monitors = fn(user, "EnumDisplayMonitors", wt.BOOL, wt.HDC, ct.POINTER(wt.RECT), self.monitor_callback, wt.LPARAM)
        self.monitor_get_ex = ct.WINFUNCTYPE(wt.BOOL, wt.HMONITOR, ct.POINTER(MonitorInfoEx))(("GetMonitorInfoW", user))
        self.visible = fn(user, "IsWindowVisible", wt.BOOL, wt.HWND)
        self.minimized = fn(user, "IsIconic", wt.BOOL, wt.HWND)
        self.maximized = fn(user, "IsZoomed", wt.BOOL, wt.HWND)
        self.owner = fn(user, "GetWindow", wt.HWND, wt.HWND, wt.UINT)
        self.style = fn(user, "GetWindowLongPtrW", ct.c_ssize_t, wt.HWND, ct.c_int)
        self.pid = fn(user, "GetWindowThreadProcessId", wt.DWORD, wt.HWND, ct.POINTER(wt.DWORD))
        self.class_name = fn(user, "GetClassNameW", ct.c_int, wt.HWND, wt.LPWSTR, ct.c_int)
        self.title = fn(user, "GetWindowTextW", ct.c_int, wt.HWND, wt.LPWSTR, ct.c_int)
        self.attribute = fn(dwm, "DwmGetWindowAttribute", ct.c_long, wt.HWND, wt.DWORD, ct.c_void_p, wt.DWORD)
        self.self_pid = os.getpid()
        self.last_foreground = None

    @staticmethod
    def rect(raw):
        return Box(raw.left, raw.top, raw.right, raw.bottom)

    def display_monitors(self):
        monitors = {}
        @self.monitor_callback
        def visit(monitor, _dc, _rect, _data):
            info = self.monitor_info_ex()
            info.size = ct.sizeof(info)
            if self.monitor_get_ex(monitor, ct.byref(info)):
                monitors[info.device.casefold()] = (int(monitor), self.rect(info.full))
            return True
        self.enum_monitors(None, None, visit, 0)
        return monitors

    def dimension(self, hwnd):
        rect = wt.RECT()
        if self.attribute(hwnd, 9, ct.byref(rect), ct.sizeof(rect)) == 0:
            box = self.rect(rect)
            return box if box.valid else None
        return None

    def label(self, hwnd, getter, max_chars):
        value = ct.create_unicode_buffer(max_chars)
        return value.value.strip() if getter(hwnd, value, max_chars) else ""

    def process(self, hwnd):
        value = wt.DWORD()
        if not self.pid(hwnd, ct.byref(value)):
            return 0
        return value.value

    def capture(self):
        foreground = self.foreground()
        if foreground and self.process(foreground) == self.self_pid:
            # An open calendar should not change the tint or active app.
            foreground = self.last_foreground
        else:
            self.last_foreground = foreground
        desktop = bool(foreground) and self.label(foreground, self.class_name, 80) in {"Progman", "WorkerW"}
        windows = []

        @self.callback
        def visit(hwnd, _):
            is_active = hwnd == foreground
            zoom = bool(self.maximized(hwnd))
            if not (zoom or is_active) or not self.visible(hwnd) or self.minimized(hwnd):
                return True
            style = self.style(hwnd, -20)
            if style & 0x80 or (self.owner(hwnd, 4) and not style & 0x40000):
                return True
            if self.process(hwnd) in (0, self.self_pid):
                return True
            if self.label(hwnd, self.class_name, 80) in {"Shell_TrayWnd", "Shell_SecondaryTrayWnd", "WorkerW", "Progman"}:
                return True
            cloak = wt.DWORD()
            if self.attribute(hwnd, 14, ct.byref(cloak), ct.sizeof(cloak)) == 0 and cloak.value:
                return True
            monitor = self.monitor_from(hwnd, 0)
            box = self.dimension(hwnd)
            if monitor and box:
                name = self.label(hwnd, self.title, 145) if is_active else ""
                windows.append(Surface(int(monitor), box, zoom, name, is_active))
            return True

        if not self.enum(visit, 0):
            return [], desktop
        return windows, desktop

    def state(self, hwnd, windows, desktop):
        monitor = self.monitor_from(hwnd, 0)
        if not monitor:
            return BarState()
        info = self.monitor_info()
        info.size = ct.sizeof(info)
        if not self.monitor_get(monitor, ct.byref(info)):
            return BarState()
        return resolve_state(int(monitor), self.rect(info.full), self.dimension(hwnd), windows, desktop)
