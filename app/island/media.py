"""Windows media bridge with opt-in native commands and isolated fixtures."""
import asyncio
from dataclasses import asdict
from datetime import timedelta
from math import isfinite
from queue import Queue, Empty, Full
import sys
from threading import Event, Thread
import time
from types import SimpleNamespace

from PySide6.QtCore import QObject, Property, Signal, Slot, QTimer
from .player_selection import PlayerSample, PlayerSelection
from .media_commands import ACTIONS
from .media_native import NativeRequest, dispatch, sample
from .seek_contract import bounds_for, target_ticks


class MediaBridge(QObject):
    changed = Signal()
    revisionChanged = Signal()
    revision = Property(int, lambda self: self._revision, notify=revisionChanged)
    sample = Signal(dict, str)
    nativeSample = Signal(object)
    finished = Signal()
    busyChanged = Signal()
    seekStateChanged = Signal()
    seekResult = Signal(object, bool)
    seekPending = Property(bool, lambda self: self._pending_seek is not None, notify=seekStateChanged)
    seekTarget = Property(float, lambda self: self._pending_seek.position_ms/1000 if self._pending_seek else 0.0, notify=seekStateChanged)
    playerRowsChanged = Signal()
    fixturePlayerRows = Property("QVariantList", lambda self: [asdict(r) for r in self._players.rows], notify=playerRowsChanged)
    commandBusy = Property(bool, lambda self: self._busy, notify=busyChanged)
    snapshot = Property("QVariantMap", lambda self: dict(self._snapshot), notify=changed)

    def __init__(self, parent, *, enabled=False, fixture=True):
        super().__init__(parent)
        self._snapshot, self._source, self._identity, self._bounds = {}, "", None, None
        self._players = PlayerSelection()
        self._revision, self._signature = 0, None
        self._fixture_enabled = bool(enabled and fixture)
        self._native_enabled = bool(enabled and not fixture and sys.platform == "win32")
        self._lease = (0, None)
        self._fixture_tracks = {}
        self._busy = False
        self._pending_seek = None
        self._seek_started = 0.0
        self._seek_origin = 0.0
        self._seek_timer = QTimer(self)
        self._seek_timer.setSingleShot(True)
        self._seek_timer.setInterval(9000)
        self._seek_timer.timeout.connect(self._clear_pending_seek)
        self.seekResult.connect(self._seek_result)
        self._commands = Queue(maxsize=1)
        self._stop = Event()
        self.sample.connect(self._receive)
        self.nativeSample.connect(self._receive_native)
        self.finished.connect(self._done)
        if self._fixture_enabled:
            self._fixture_tracks = {
                "fixture_a": dict(title="Faixa de ensaio A", artist="Fonte ficticia",
                                  playing=True, duration=194, position=42, canSeek=True, seekMin=0, seekMax=194),
                "fixture_b": dict(title="Faixa de ensaio B", artist="Fonte ficticia",
                                  playing=False, duration=90, position=9, canSeek=True, seekMin=0, seekMax=90),
            }
            self._players.update([PlayerSample("fixture_a", "Player A", True), PlayerSample("fixture_b", "Player B")])
            self._receive(self._fixture_tracks["fixture_a"], "fixture_a")
        elif self._native_enabled:
            Thread(target=self._worker, name="luma-media-local", daemon=True).start()

    @Slot(int, result=bool)
    def selectFixturePlayer(self, token):
        if not (self._native_enabled or self._fixture_enabled) or self._stop.is_set():
            return False
        if token == 0:
            self._players.follow_system()
        elif not self._players.select(token):
            return False
        key = self._players.selected_key
        self._lease = (self._lease[0] + 1, key)
        self.playerRowsChanged.emit()
        if self._fixture_enabled:
            key = key or "fixture_a"
            self._receive(self._fixture_tracks[key], key)
        else:
            self._identity = None
            self._bounds = None
            self._receive({k: v for k, v in self._snapshot.items() if not k.startswith("can")}, "")
        return True

    @Slot(dict, str)
    def _receive(self, snapshot, source=""):
        if self._stop.is_set():
            return
        mark = (source, self._identity, self._bounds, snapshot.get("title"), snapshot.get("duration"))
        if mark != self._signature:
            self._clear_pending_seek()
            self._signature = mark
            self._revision += 1
            self.revisionChanged.emit()
        self._source = source
        if snapshot != self._snapshot:
            self._snapshot = snapshot
            self.changed.emit()
        if self._pending_seek and snapshot.get("canSeek"):
            observed = snapshot["position"]
            target = self._pending_seek.position_ms/1000
            elapsed = max(0.0, time.monotonic()-self._seek_started)
            # Prevent the old playing timeline from satisfying a forward seek
            # merely by reaching the requested time normally.
            plausible = target-.8 <= observed <= target+(elapsed*8 if snapshot.get("playing") else 0)+.8
            prior = self._seek_origin
            old_timeline = prior-.8 <= observed <= prior+(elapsed if snapshot.get("playing") else 0)+.8
            if plausible and (not old_timeline or abs(target-prior)<.8):
                self._clear_pending_seek()

    def _clear_pending_seek(self):
        if self._pending_seek is not None:
            self._pending_seek = None
            self._seek_timer.stop()
            self.seekStateChanged.emit()

    @Slot(object, bool)
    def _seek_result(self, req, accepted):
        if req is self._pending_seek and not accepted:
            self._clear_pending_seek()

    @Slot(object)
    def _receive_native(self, payload):
        lease, data = payload
        if self._stop.is_set() or lease != self._lease:
            return
        snapshot, source, bounds, identity, rows = data
        before = self._players.rows
        self._players.update(rows)
        if self._players.rows != before:
            self.playerRowsChanged.emit()
        if self._players.selected_key != lease[1]:
            self._lease = (lease[0] + 1, self._players.selected_key)
            snapshot, source, identity, bounds = {}, "", None, None
        self._identity, self._bounds = identity, bounds
        self._receive(snapshot, source)

    @Slot()
    def _done(self):
        self._busy = False
        self.busyChanged.emit()

    def _queue(self, action, *, position_ms=0):
        if (not self._native_enabled or self._busy or self._pending_seek is not None or self._stop.is_set() or
                not self._source or self._identity is None):
            return False
        req = NativeRequest(action, self._source, self._identity, self._lease,
                            time.monotonic()+2.7, self._bounds, position_ms)
        try:
            self._commands.put_nowait(req)
        except Full:
            return False
        if action == "seek":
            self._pending_seek = req
            self._seek_started = time.monotonic()
            self._seek_origin = self._snapshot.get("position", 0.0)
            self._seek_timer.start()
            self.seekStateChanged.emit()
        self._busy = True
        self.busyChanged.emit()
        return True

    @Slot(str, result=bool)
    def command(self, action):
        spec = ACTIONS.get(action)
        return bool(spec and self._snapshot.get(spec[2]) and self._queue(action))

    @Slot(float, int, result=bool)
    def seekForRevision(self, seconds, revision):
        return revision == self._revision and self.seek(seconds)

    @Slot(float, result=bool)
    def seek(self, seconds):
        if (self._stop.is_set() or not isfinite(seconds) or not self._snapshot.get("canSeek")
                or not self._snapshot["seekMin"] <= seconds <= self._snapshot["seekMax"]):
            return False
        ms = round(seconds * 1000)
        if self._fixture_enabled and self._source in self._fixture_tracks:
            snapshot = dict(self._fixture_tracks[self._source])
            duration = timedelta(seconds=snapshot["duration"])
            timeline = SimpleNamespace(start_time=timedelta(), end_time=duration,
                                       min_seek_time=timedelta(), max_seek_time=duration)
            b = bounds_for(timeline, SimpleNamespace(controls=SimpleNamespace(is_playback_position_enabled=True)))
            ts = time.monotonic()
            if target_ticks(b, b, position_ms=ms, now=ts, deadline=ts+1, same_session_and_track=True) is None:
                return False
            snapshot["position"] = ms/1000
            self._fixture_tracks[self._source] = snapshot
            self._receive(snapshot, self._source)
            return True
        return self._queue("seek", position_ms=ms)

    def close(self):
        self._clear_pending_seek()
        self._stop.set()
        self._lease = (self._lease[0]+1, None)

    def _worker(self):
        try:
            from winrt.windows.media.control import (
                GlobalSystemMediaTransportControlsSessionManager as Manager,
                GlobalSystemMediaTransportControlsSessionPlaybackStatus as Status,
            )
        except ImportError:
            return

        async def loop():
            manager, last_sample, next_sample = None, None, 0.0
            art_cache = {}
            while not self._stop.is_set():
                try:
                    if manager is None:
                        manager = await asyncio.wait_for(Manager.request_async(), timeout=2)
                    lease = self._lease
                    try:
                        request = self._commands.get_nowait()
                    except Empty:
                        request = None
                    if request is not None:
                        accepted = False
                        try:
                            accepted = await dispatch(manager, request, lambda: self._lease)
                        finally:
                            if request.action == "seek":
                                self.seekResult.emit(request, accepted)
                            self.finished.emit()
                        next_sample = 0
                    clock = time.monotonic()
                    if lease != last_sample or clock >= next_sample:
                        last_sample, next_sample = lease, clock + 1.25
                        data = await sample(manager, Status.PLAYING, lease[1], art_cache)
                        if lease == self._lease and not self._stop.is_set():
                            self.nativeSample.emit((lease, data))
                except (TimeoutError, OSError, RuntimeError, ValueError):
                    manager = None
                    try:
                        self._commands.get_nowait()
                    except Empty:
                        pass
                    self.finished.emit()
                    if not self._stop.is_set():
                        self.nativeSample.emit((self._lease, ({}, "", None, None, ())))
                    await asyncio.sleep(.45)
                await asyncio.sleep(.12)
        asyncio.run(loop())
