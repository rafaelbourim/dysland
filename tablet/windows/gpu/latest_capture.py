from threading import Condition, Thread
from time import monotonic, perf_counter

from frame_unavailable import NoFreshFrame
from stream_profile import USB_FPS
from windows_monitor_module import BoundDisplaySource


class NewestFrame:
    """One slot. Producer and consumer use this only under the owner condition."""
    def __init__(self, fresh_limit=None):
        self.pending = None
        self.replaced = 0
        self.stale = 0
        self.fresh_limit = fresh_limit

    def publish(self, raw, timing, when):
        if self.pending is not None:
            self.replaced += 1
        # bytes(bytes_input) is a no-op. Mutable/shared provider buffers
        # are snapshotted before producer and encoder can run concurrently.
        self.pending = (bytes(raw), timing, when)

    def take(self, now):
        if self.pending is None:
            raise NoFreshFrame()
        (raw, timing, when), self.pending = self.pending, None
        age = max(0, now - when)
        if self.fresh_limit is not None and age > self.fresh_limit:
            self.stale += 1
            raise NoFreshFrame()
        self.last_age = age
        self.last_replaced = self.replaced
        self.last_stale = self.stale
        self.replaced = self.stale = 0
        return raw, timing


class LatestCapture:
    """Capture thread owns the provider; encoder and transport remain on caller."""

    def __init__(self, factory, allowed, deadline, clock=monotonic, *, fresh_limit=None):
        self.cv = Condition()
        self.source = self.failure = None
        self.slot = NewestFrame(fresh_limit)
        self.cancelled = False
        self.last_frame_timing = {}
        self.worker = Thread(target=self._run, args=(factory, allowed, deadline, clock),
                             daemon=True, name="dysland-capture-owner")
        self.worker.start()
        try:
            with self.cv:
                if not self.cv.wait_for(lambda: self.source is not None or self.failure, 5):
                    raise TimeoutError("Capture owner did not initialize")
                self._check()
                self.geometry = self.source.geometry
        except BaseException:
            self.close()
            raise

    def _check(self):
        if self.failure is not None:
            raise self.failure
        if self.cancelled:
            raise PermissionError("Capture owner closed")

    def _run(self, factory, allowed, deadline, clock):
        try:
            if clock() >= deadline or not allowed():
                raise PermissionError("Capture not authorized")
            with factory() as source:
                if type(source) is not BoundDisplaySource:
                    raise TypeError("Capture owner requires bound source")
                with self.cv:
                    self.source = source
                    self.cv.notify_all()
                index = 0
                while True:
                    began = perf_counter()
                    with self.cv:
                        if self.cancelled:
                            return
                    if clock() >= deadline or not allowed():
                        raise PermissionError("Capture no longer authorized")
                    try:
                        raw = source.frame_nv12(index)
                    except NoFreshFrame:
                        raw = None
                    if clock() >= deadline or not allowed():
                        raise PermissionError("Capture no longer authorized")
                    timings = dict(source.last_frame_timing)
                    timings["owner_capture_ms"] = perf_counter() - began
                    with self.cv:
                        if self.cancelled:
                            return
                        if raw is not None:
                            self.slot.publish(raw, timings, perf_counter())
                            index += 1
                            self.cv.notify_all()
                            raw = None
                        if self.slot.pending is not None:
                            self.cv.wait_for(lambda: self.cancelled,
                                             max(0, 1 / USB_FPS - (perf_counter() - began)))
        except Exception as exc:
            with self.cv:
                self.slot.pending = None
                self.failure = exc.with_traceback(None)
                self.cv.notify_all()

    def frame_nv12(self, index):
        with self.cv:
            self.cv.wait_for(lambda: self.slot.pending is not None or self.failure or self.cancelled,
                             .008)
            self._check()
            data, self.last_frame_timing = self.slot.take(perf_counter())
            self.last_frame_timing["capture_slot_age_ms"] = self.slot.last_age
            self.last_frame_timing["capture_slot_replaced_frames"] = self.slot.last_replaced / 1000
            self.last_frame_timing["capture_slot_stale_frames"] = self.slot.last_stale / 1000
            return data

    def _prove(self, orientation=None):
        # These exact BoundDisplaySource methods query Windows metadata only.
        # They never touch the capture owner's D3D or COM resources.
        with self.cv:
            self._check()
        valid = (self.source.still_valid() if orientation is None else
                 self.source.still_valid_with_orientation(orientation))
        with self.cv:
            self._check()
        return valid

    def still_valid(self):
        return self._prove()

    def still_valid_with_orientation(self, rotation):
        return self._prove(rotation)

    def close(self):
        with self.cv:
            self.cancelled = True
            self.slot.pending = None
            self.cv.notify_all()
        self.worker.join(5)
        if self.worker.is_alive():
            raise TimeoutError("Capture owner did not stop; rotation not applied")

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()
