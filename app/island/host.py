"""Standalone Island chrome: never loads the installed Luma/Python providers."""
import argparse
from pathlib import Path
import sys

from PySide6.QtCore import QObject, Property, QTimer, QUrl, Signal, Slot, Qt
from PySide6.QtGui import QColor, QFontDatabase, QGuiApplication
from PySide6.QtQuick import QQuickView

from .geometry import place
from .artwork_item import register as register_artwork
from .lyrics_bridge import LyricsBridge
from .timers import TimerBridge
from .media import MediaBridge
from .mixer_bridge import MixerBridge
from .island_agenda import IslandAgenda
from .windows_shelf import WindowsShelf
from .recorder_windows import Recorder
from .eq_bridge import Equalizer
from .motion_preference import reduced_motion_enabled

HERE = Path(__file__).resolve().parent


class IslandState(QObject):
    """QML projection with local timers and no conversation command bridge."""
    changed = Signal()
    reducedMotionChanged = Signal()
    controlSystem = Property(QObject, lambda self: self._timers, constant=True)
    media = Property(QObject, lambda self: self._media, constant=True)
    lyrics = Property(QObject, lambda self: self._lyrics, constant=True)
    mixer = Property(QObject, lambda self: self._mixer, constant=True)
    agenda = Property(QObject, lambda self: self._agenda, constant=True)
    shelf = Property(QObject, lambda self: self._shelf, constant=True)
    plannerEnabled = Property(bool, lambda self: self._planner_enabled, constant=True)
    recorder = Property(QObject, lambda self: self._recorder, constant=True)
    equalizer = Property(QObject, lambda self: self._eq, constant=True)
    fontFamily = Property(str, lambda self: self._font, constant=True)
    busy = Property(bool, lambda self: self._busy, notify=changed)
    listening = Property(bool, lambda self: self._listening, notify=changed)
    conversationTitle = Property(str, lambda self: self._title, notify=changed)
    messages = Property("QStringList", lambda self: list(self._messages), notify=changed)
    reducedMotion = Property(bool, lambda self: self._reduced, notify=reducedMotionChanged)

    def __init__(self, reduced=False, sample=False, parent=None, *, fixture=True, timer_model=None, timer_sound=None, media=False, media_fixture=None, mixer_mode="disabled", planner=None, recorder=None, eq_fixture=False, eq_folder=None):
        super().__init__(parent)
        self._font = "Segoe UI"
        self._busy = self._listening = False
        self._title = "Conversa de teste" if sample else "Dysland"
        self._messages = ("A Ilha abre sem ligar o agente.",
                          "Esta conversa é sintética e fica só na memória.") if sample else ()
        self._reduced = reduced
        self._media = MediaBridge(self, enabled=media, fixture=fixture if media_fixture is None else media_fixture)
        self._lyrics = LyricsBridge(self,self._media,fixture)
        self._mixer = MixerBridge(self, mode=mixer_mode)
        self._recorder = Recorder(self, Path(recorder) if recorder else None)
        self._eq=Equalizer(self,eq_folder if eq_folder is not None else planner,fixture=eq_fixture)
        self._planner_enabled = planner is not None
        self._shelf = WindowsShelf(self, Path(planner)/'shelf.json') if self._planner_enabled else None
        self._agenda = IslandAgenda(self, path=Path(planner)/'context.sqlite3', autostart=False, transfers=self._shelf) if self._planner_enabled else None
        if self._planner_enabled:
            self._agenda.fileRequested.connect(self._shelf.openPath)
        self._timers = TimerBridge(self, fixture=fixture, model=timer_model, sound=timer_sound)

    def set_snapshot(self, *, busy=False, listening=False):
        self._busy, self._listening = bool(busy), bool(listening)
        self.changed.emit()

    def set_reduced_motion(self, value):
        if self._reduced != bool(value):
            self._reduced = bool(value)
            self.reducedMotionChanged.emit()


class LocalDraftChat(QObject):
    """The standalone Island always has a read-only, in-memory draft backend."""

    enabled = Property(bool, lambda self: False, constant=True)
    pending = Property(bool, lambda self: False, constant=True)
    cancelling = Property(bool, lambda self: False, constant=True)
    label = Property(str, lambda self: "Agente ainda não conectado", constant=True)
    entries = Property("QVariantList", lambda self: [], constant=True)

    @Slot(str, result=bool)
    def send(self, _text):
        return False

    @Slot()
    def cancel(self):
        pass


class IslandHost(QObject):
    def __init__(self, app, *, state=None, top_offset=0, chat=None):
        super().__init__(app)
        self.app = app
        self.state = state or IslandState()
        self.top_offset = max(0, int(top_offset))
        self.view = QQuickView()
        self.view.setTitle("Luma · Ilha em desenvolvimento")
        self.view.setFlags(Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint |
                           Qt.WindowType.WindowStaysOnTopHint)
        self.view.setColor(QColor(0, 0, 0, 0))
        self.view.setResizeMode(QQuickView.ResizeMode.SizeRootObjectToView)
        self.view.rootContext().setContextProperty("luma", self.state)
        self.chat = chat if chat is not None else LocalDraftChat(self)
        self.view.rootContext().setContextProperty("lumaChat", self.chat)
        register_artwork()
        self.view.setSource(QUrl.fromLocalFile(str(HERE / "Island.qml")))
        if self.view.status() != QQuickView.Status.Ready:
            raise RuntimeError("; ".join(e.toString() for e in self.view.errors()))
        self.root = self.view.rootObject()
        self._screen = None
        self._place_timer = QTimer(self, singleShot=True, interval=0)
        self._place_timer.timeout.connect(self._place)
        self.root.footprintWidthChanged.connect(self.queue_place)
        self.root.footprintHeightChanged.connect(self.queue_place)
        self.root.nativeResizingChanged.connect(self.queue_place)
        self.root.prepareNativeMotion.connect(self._place)
        self._held_geometry = None
        self.app.primaryScreenChanged.connect(self._set_screen)
        self.app.aboutToQuit.connect(self.view.close)
        self.app.aboutToQuit.connect(self.state.controlSystem.close)
        self.app.aboutToQuit.connect(self.state.media.close)
        self.app.aboutToQuit.connect(self.state.lyrics.close)
        self.app.aboutToQuit.connect(self.state.mixer.close)
        self.app.aboutToQuit.connect(self.state.recorder.close)
        if self.state.agenda:
            self.app.aboutToQuit.connect(self.state.agenda.close)
        self._set_screen(self.app.primaryScreen())
        self._place()
        self.view.show()

    def _set_screen(self, screen):
        if self._screen is not None:
            try:
                self._screen.availableGeometryChanged.disconnect(self.queue_place)
            except RuntimeError:
                pass
        self._screen = screen
        if screen is not None:
            self.view.setScreen(screen)
            screen.availableGeometryChanged.connect(self.queue_place)
            self.queue_place()

    @Slot()
    def queue_place(self):
        if not self._place_timer.isActive():
            self._place_timer.start()

    def _place(self):
        if self._screen is None:
            return
        area = self._screen.availableGeometry()
        shift = min(self.top_offset, max(0, area.height() - 54))
        area.setTop(area.top() + shift)
        self.root.setProperty("monitorWidth", area.width())
        self.root.setProperty("monitorHeight", area.height())
        if self.root.property("nativeResizing"):
            prev = self._held_geometry
            w = max(prev[2] if prev else 0, round(self.root.property("nativeMotionWidth")))
            h = max(prev[3] if prev else 0, round(self.root.property("nativeMotionHeight")))
            self._held_geometry = place(area.getRect(), w, h)
            geometry = self._held_geometry
        else:
            self._held_geometry = None
            geometry = place(area.getRect(), int(self.root.property("footprintWidth")),
                             int(self.root.property("footprintHeight")))
        if self.view.geometry().getRect() != geometry:
            self.view.setGeometry(*geometry)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--fixture", action="store_true", help="Usa exclusivamente uma sessão sintética")
    parser.add_argument("--reduced-motion", action="store_true")
    parser.add_argument("--media", action="store_true", help="Exibe metadados da sessão local; não comanda reprodução")
    args = parser.parse_args()
    if sys.platform != "win32" and not args.fixture:
        parser.error("Em Linux, execute somente com --fixture para evitar interferir na instalação.")
    app = QGuiApplication([])
    reduced = reduced_motion_enabled(force=args.reduced_motion, fixture=args.fixture)
    host = IslandHost(app, state=IslandState(reduced, args.fixture, media=args.media, fixture=args.fixture))
    try:
        return app.exec()
    finally:
        host.view.close()


if __name__ == "__main__":
    sys.exit(main())
