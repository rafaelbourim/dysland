"""Read the Windows client-area animation preference without changing it."""
import sys

_SPI_GETCLIENTAREAANIMATION = 0x1042


def _windows_animations_enabled():
    from ctypes import WinDLL, byref
    from ctypes.wintypes import BOOL, PVOID, UINT

    get = WinDLL("user32", use_last_error=True).SystemParametersInfoW
    get.argtypes = (UINT, UINT, PVOID, UINT)
    get.restype = BOOL
    enabled = BOOL()
    if not get(_SPI_GETCLIENTAREAANIMATION, 0, byref(enabled), 0):
        return None
    return bool(enabled.value)


def reduced_motion_enabled(*, force=False, fixture=False, platform=None, read=None):
    """Only real Windows sessions query the platform; fixtures are deterministic."""
    if force:
        return True
    if fixture or (sys.platform if platform is None else platform) != "win32":
        return False
    try:
        return (read or _windows_animations_enabled)() is False
    except (OSError, AttributeError, ImportError):
        return False
