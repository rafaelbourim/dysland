"""Timer bridge for the isolated Island host. No installed profile is read."""
from pathlib import Path
import sys

from PySide6.QtCore import QObject, Property, QLockFile, QStandardPaths, QTimer, Signal, Slot

from .timer_model import Timers


def windows_uptime():
    from ctypes import WinDLL, c_ulonglong
    ticks = WinDLL("kernel32").GetTickCount64
    ticks.argtypes = []
    ticks.restype = c_ulonglong
    return lambda: ticks() / 1000


def windows_chime():
    import winsound
    winsound.MessageBeep(winsound.MB_OK)


class TimerBridge(QObject):
    changed = Signal()
    timers = Property("QVariantList", lambda self: self._rows, notify=changed)
    currentTimer = Property("QVariantMap", lambda self: self._current, notify=changed)
    message = Property(str, lambda self: self._message, notify=changed)
    soundAvailable = Property(bool, lambda self: self._sound is not None, constant=True)

    def __init__(self, parent, *, fixture, model=None, sound=None):
        super().__init__(parent)
        self._lock = None
        storage_message = ""
        if model is None and not fixture and sys.platform == "win32":
            root = Path(QStandardPaths.writableLocation(QStandardPaths.StandardLocation.GenericDataLocation))
            folder = root / "Luma" / "Windows" / "Island"
            try:
                folder.mkdir(parents=True, exist_ok=True)
                lock = QLockFile(str(folder / "timers.lock"))
                if lock.tryLock(0):
                    self._lock = lock
                else:
                    storage_message = "Outra instância usa o arquivo. Temporizadores só nesta sessão."
            except OSError:
                storage_message = "Pasta indisponível. Temporizadores só nesta sessão."
            model = Timers(folder / "timers.json" if self._lock else None, elapsed=windows_uptime())
            sound = windows_chime if sound is None else sound
        self.model = model or Timers()
        self._storage_message, self._sound = storage_message, sound
        self._action_error = ""
        self._sound_error = ""
        self._rows, self._current, self._message = [], {}, ""
        self._scheduler = QTimer(self, interval=250)
        self._scheduler.timeout.connect(self.refresh)
        self.refresh()

    @Slot(int, str, bool, bool)
    def addTimer(self, seconds, label, focus, sound):
        ident = self.model.start(seconds, label, focus, sound and self._sound is not None)
        if not ident:
            self._action_error = "Limite de 32 temporizadores ou duração inválida."
        else:
            self._action_error = ""
        self.refresh()

    @Slot(str, str)
    def timerAction(self, ident, action):
        self.model.act(ident, action)
        if action == "remove":
            self._action_error = ""
        self.refresh()

    @Slot()
    def refresh(self):
        completed = self.model.tick()
        if self._sound and any(row.get("sound") for row in completed):
            try:
                self._sound()
                self._sound_error = ""
            except (OSError, RuntimeError):
                self._sound_error = "O aviso sonoro não pôde ser reproduzido."
        rows = self.model.snapshot()
        # The QML model receives stable public fields only; prediction is fixed
        # during a running interval so Date() can render without jitter.
        public = ("id", "label", "state", "remaining", "finishAt", "focus")
        rows = [{key: row.get(key, False) for key in public} for row in rows]
        for row in rows:
            row["finishAt"] = round(row["finishAt"])
        current = next((row for row in rows if row["id"] == self.model.selected), rows[-1] if rows else {})
        message = self.model.error or self._sound_error or self._action_error or self._storage_message
        if (rows, current, message) != (self._rows, self._current, self._message):
            self._rows, self._current, self._message = rows, current, message
            self.changed.emit()
        if any(row["state"] == "running" for row in rows):
            if not self._scheduler.isActive():
                self._scheduler.start()
        else:
            self._scheduler.stop()

    @Slot()
    def close(self):
        self._scheduler.stop()
        if self._lock:
            self._lock.unlock()
            self._lock = None
