"""Translate a confirmed position within a displayed media timeline. No device I/O."""
from dataclasses import dataclass
from datetime import timedelta

_MAX_TICKS = (1 << 63) - 1

def _ticks(value):
    if type(value) is not timedelta:
        return None
    return ((value.days * 86400 + value.seconds) * 1_000_000 + value.microseconds) * 10

@dataclass(frozen=True)
class Bounds:
    origin: int
    end: int
    first: int
    last: int

def bounds_for(timeline, playback):
    flags = getattr(playback, 'controls', None)
    if getattr(flags, 'is_playback_position_enabled', False) is not True:
        return None
    names = ('start_time', 'end_time', 'min_seek_time', 'max_seek_time')
    origin, end, minimum, maximum = (_ticks(getattr(timeline, name, None)) for name in names)
    if any(x is None or not 0 <= x <= _MAX_TICKS for x in (origin, end, minimum, maximum)):
        return None
    first, last = max(origin, minimum), min(end, maximum)
    if origin >= end or first >= last:
        return None
    return Bounds(origin, end, first, last)

def target_ticks(shown, fresh, *, position_ms, now, deadline, same_session_and_track):
    """Call only after validating the same session and track with the live adapter."""
    if same_session_and_track is not True or shown is None or fresh is None:
        return None
    # Do not translate a stale slider onto a new live window or duration.
    if shown != fresh:
        return None
    if any(type(x) not in (int, float) or not -1e15 < x < 1e15
           for x in (now, deadline)) or not (now < deadline <= now + 3):
        return None
    if type(position_ms) is not int or not 0 <= position_ms <= _MAX_TICKS // 10_000:
        return None
    target = fresh.origin + position_ms * 10_000
    if fresh.first <= target <= fresh.last:
        return target
    return None
