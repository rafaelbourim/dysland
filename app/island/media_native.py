"""Only the currently displayed Windows media session may receive controls."""
import asyncio
from dataclasses import dataclass
from datetime import datetime, timezone
import time

from .media_projection import clean, timeline_position
from .media_commands import ACTIONS, capabilities
from .player_selection import PlayerSample
from .seek_contract import bounds_for, target_ticks

def catalog(manager):
    sessions = tuple(manager.get_sessions())
    active = manager.get_current_session()
    default = active.source_app_user_model_id if active is not None else ""
    return sessions, default

def locate(sessions, key):
    matches = [s for s in sessions if s.source_app_user_model_id == key]
    return matches[0] if key and len(matches) == 1 else None

def fingerprint(info):
    return tuple(getattr(info, field, None) for field in
                 ("title", "artist", "album_title", "album_artist", "track_number", "subtitle"))

def public_label(key):
    stem = key.split("!")[0].split("_")[0].removesuffix(".exe")
    names = ("Spotify", "Chrome", "Edge", "Firefox", "VLC", "Media Player",
             "Apple Music", "Amazon Music", "Deezer", "TIDAL")
    return next((n for n in names if n.lower().replace(" ", "") in stem.lower().replace(" ", "")),
                clean(stem)[:48] or "Player do Windows")

def rows(sessions, default):
    return tuple(PlayerSample(s.source_app_user_model_id, public_label(s.source_app_user_model_id),
                              s.source_app_user_model_id == default) for s in sessions)

async def artwork(reference):
    # Media-session thumbnails only; no files, URLs, microphone, or audio reads.
    if reference is None:
        return ""
    import base64
    from winrt.windows.storage.streams import DataReader
    stream = await reference.open_read_async()
    with stream:
        n = int(stream.size)
        if not 12 <= n <= 524288:
            return ""
        with DataReader(stream.get_input_stream_at(0)) as reader:
            if await reader.load_async(n) != n:
                return ""
            payload = bytearray(n)
            reader.read_bytes(payload)
    if payload.startswith(b"\x89PNG\r\n\x1a\n"):
        kind = "png"
    elif payload.startswith(b"\xff\xd8\xff"):
        kind = "jpeg"
    elif payload[:4] == b"RIFF" and payload[8:12] == b"WEBP":
        kind = "webp"
    else:
        return ""
    return "data:image/" + kind + ";base64," + base64.b64encode(payload).decode("ascii")

async def sample(manager, playing_status, desired, art_cache=None):
    sessions, default = catalog(manager)
    players = rows(sessions, default)
    key = desired or default
    session = locate(sessions, key)
    if session is None:
        return {}, "", None, None, players
    info = await asyncio.wait_for(session.try_get_media_properties_async(), timeout=.75)
    playback = session.get_playback_info()
    if info is None or playback is None or not clean(info.title):
        return {}, "", None, None, players
    current, default_now = catalog(manager)
    if (desired is None and default_now != key) or locate(current, key) is None:
        return {}, "", None, None, rows(current, default_now)
    timeline = session.get_timeline_properties()
    playing = playback.playback_status == playing_status
    duration, position = timeline_position(timeline, playback, playing=playing, now=datetime.now(timezone.utc))
    bounds = bounds_for(timeline, playback)
    visible = dict(title=clean(info.title), artist=clean(info.artist), album=clean(getattr(info,"album_title", "")), playerName=public_label(key), playing=playing,
                   duration=duration, position=position, **capabilities(playback))
    if bounds is not None:
        visible.update(canSeek=True, seekMin=(bounds.first-bounds.origin)/10_000_000,
                       seekMax=(bounds.last-bounds.origin)/10_000_000)
    identity = fingerprint(info)
    if art_cache is not None:
        stamp = (key, identity)
        entry = art_cache.get(stamp)
        if entry is None or (not entry[1] and time.monotonic()-entry[0]>12):
            image = ""
            try:
                image = await asyncio.wait_for(artwork(getattr(info,"thumbnail",None)),timeout=.38)
            except (TimeoutError,OSError,RuntimeError,ValueError,TypeError,ImportError,AttributeError):
                pass
            art_cache.clear()
            art_cache[stamp]=(time.monotonic(),image)
        visible["coverData"] = art_cache[stamp][1]
    return visible, key, bounds, identity, rows(current, default_now)

@dataclass(frozen=True)
class NativeRequest:
    action: str
    source: str
    identity: tuple
    lease: tuple
    deadline: float
    bounds: object = None
    position_ms: int = 0

async def dispatch(manager, request, current_lease, *, now=time.monotonic):
    if current_lease() != request.lease or now() >= request.deadline:
        return False
    desired = request.lease[1]
    sessions, default = catalog(manager)
    if (desired or default) != request.source:
        return False
    session = locate(sessions, request.source)
    if session is None:
        return False
    info = await asyncio.wait_for(session.try_get_media_properties_async(), timeout=.65)
    if info is None or fingerprint(info) != request.identity:
        return False
    sessions, default = catalog(manager)
    if current_lease() != request.lease or (desired or default) != request.source or now() >= request.deadline:
        return False
    session = locate(sessions, request.source)
    if session is None:
        return False
    # Keep the session object that supplied the media fingerprint. WinRT wrappers
    # need not have Python identity; lookup checks uniqueness and default again.
    checked = await asyncio.wait_for(session.try_get_media_properties_async(), timeout=.65)
    if checked is None or fingerprint(checked) != request.identity:
        return False
    present, default = catalog(manager)
    if (desired or default) != request.source or locate(present, request.source) is None:
        return False
    pb = session.get_playback_info()
    if current_lease() != request.lease or now() >= request.deadline:
        return False
    if request.action == "seek":
        ticks = target_ticks(request.bounds, bounds_for(session.get_timeline_properties(), pb),
                             position_ms=request.position_ms, now=now(), deadline=request.deadline,
                             same_session_and_track=True)
        if ticks is None:
            return False
        op = session.try_change_playback_position_async(ticks)
    else:
        spec = ACTIONS.get(request.action)
        if not spec or not getattr(getattr(pb, "controls", None), spec[0], False):
            return False
        op = getattr(session, spec[1])()
    return bool(await asyncio.wait_for(op, timeout=1.0))
