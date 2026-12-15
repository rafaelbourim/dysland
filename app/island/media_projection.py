"""Sanitize and project current-media samples independently of Qt and WinRT."""
from datetime import datetime, timedelta, timezone
from math import isfinite


def clean(value):
    if not isinstance(value, str):
        return ""
    return " ".join("".join(c if c.isprintable() else " " for c in value[:1024]).split())[:180]


def timeline_position(timeline, playback, *, playing, now):
    if timeline is None:
        return 0.0, 0.0
    start = getattr(timeline, "start_time", None)
    end = getattr(timeline, "end_time", None)
    position = getattr(timeline, "position", None)
    if not all(isinstance(value, timedelta) for value in (start, end, position)):
        return 0.0, 0.0

    duration = end.total_seconds() - start.total_seconds()
    if duration <= 0:
        return 0.0, 0.0
    elapsed = min(duration, max(0.0, position.total_seconds() - start.total_seconds()))

    if playing:
        updated = getattr(timeline, "last_updated_time", None)
        rate = getattr(playback, "playback_rate", None)
        if rate is None:
            rate = 1.0
        # Some apps publish a stale origin or an unsupported timestamp. Prefer
        # a stationary bar to an unbounded guess. A new sample can move backward.
        if (isinstance(updated, datetime) and updated.utcoffset() is not None
                and isinstance(rate, (float, int)) and not isinstance(rate, bool)
                and isfinite(rate) and 0 < rate <= 8):
            age = (now - updated).total_seconds()
            if age > 0:
                elapsed = min(duration, elapsed + min(age, 120.0) * rate)
    return duration, elapsed


async def project(manager, playing_status, *, utc_now=lambda: datetime.now(timezone.utc)):
    session = manager.get_current_session()
    if session is None:
        return {}
    info = await session.try_get_media_properties_async()
    playback = session.get_playback_info()
    if info is None or playback is None:
        return {}
    title, artist = clean(info.title), clean(info.artist)
    if not title:
        return {}

    playing = playback.playback_status == playing_status
    duration, position = timeline_position(
        session.get_timeline_properties(), playback, playing=playing, now=utc_now()
    )
    # WinRT wrappers do not guarantee Python identity. App identifiers are
    # checked in memory to discard obvious switches, never sent to the UI.
    current = manager.get_current_session()
    if current is None or current.source_app_user_model_id != session.source_app_user_model_id:
        return {}
    from .media_commands import capabilities
    return dict(title=title, artist=artist, playing=playing, duration=duration, position=position, **capabilities(playback))
