"""Allowlisted playback commands for the Windows session already shown in Luma."""
from dataclasses import dataclass
import asyncio
import time

from .media_projection import clean

ACTIONS={
    'previous':('is_previous_enabled','try_skip_previous_async','canPrevious'),
    'play_pause':('is_play_pause_toggle_enabled','try_toggle_play_pause_async','canPlayPause'),
    'next':('is_next_enabled','try_skip_next_async','canNext'),
}

def capabilities(playback):
    controls=getattr(playback,'controls',None)
    return {key:bool(getattr(controls,flag,False)) for flag,_,key in ACTIONS.values()}

@dataclass(frozen=True)
class MediaRequest:
    action: str
    source: str
    title: str
    artist: str
    deadline: float

async def apply(manager, request, *, now=time.monotonic):
    mapping=ACTIONS.get(request.action)
    if mapping is None or now()>=request.deadline:
        return False
    flag,method,_=mapping
    session=manager.get_current_session()
    if session is None or session.source_app_user_model_id!=request.source:
        return False
    info=await asyncio.wait_for(session.try_get_media_properties_async(),timeout=0.65)
    if (info is None or clean(info.title)!=request.title or clean(info.artist)!=request.artist
            or now()>=request.deadline):
        return False
    current=manager.get_current_session()
    if current is None or current.source_app_user_model_id!=request.source:
        return False
    if not getattr(getattr(session.get_playback_info(),'controls',None),flag,False):
        return False
    # No fallback and no retry, including a timeout after dispatch.
    return bool(await asyncio.wait_for(getattr(session,method)(),timeout=1))
