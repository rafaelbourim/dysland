"""A per-screen Qt host for the original Luma top bar's glass and calendar."""
from pathlib import Path
from PySide6.QtCore import QMetaObject, QObject, Property, QTimer, QUrl, Signal, Slot, Qt
from PySide6.QtGui import QColor, QDesktopServices
from PySide6.QtQuick import QQuickView
from shiboken6 import isValid

from .native import BarState, WindowsState
from .reservation import TopReservations
from .status import battery, network
from .audio_read import read_output
from .display_read import label, window_display
from .window_menu import MenuSession, WindowsMenu
from PySide6.QtGui import QGuiApplication


class BarBridge(QObject):
    changed = Signal()
    statusChanged = Signal()
    audioChanged = Signal()
    displayChanged = Signal()
    panelClaimed = Signal()
    panelBlockChanged = Signal()

    @Property(bool, notify=panelBlockChanged)
    def panelsBlocked(self):
        return self._panels_blocked

    def blockPanels(self, blocked):
        if blocked != self._panels_blocked:
            self._panels_blocked = blocked
            if blocked:
                self.closeWindowMenu()
            self.panelBlockChanged.emit()

    @Slot()
    def claimPanel(self):
        self.panelClaimed.emit()

    @Property(bool, constant=True)
    def actionsAllowed(self):
        return self._actions_allowed

    def __init__(self, parent, read_display=window_display, window_menu=None, *, actions_allowed=True):
        super().__init__(parent)
        self._actions_allowed=actions_allowed
        self._panels_blocked = False
        self.read_display = read_display
        self.window_menu = MenuSession(window_menu)
        self.state = BarState()
        self.audio = (-1, False)
        self.mode = None
        self.openDisplaySettings = QDesktopServices.openUrl
        self.openSoundSettings = QDesktopServices.openUrl
        self.openConnectionSettings = QDesktopServices.openUrl
        self.power = (-1, False, False)
        self.links = ("offline", "Estado de rede indisponível")

    @Slot(result="QVariantList")
    def openWindowMenu(self):
        return [] if self._panels_blocked or not self.actionsAllowed else self.window_menu.open()

    @Slot()
    def closeWindowMenu(self):
        self.window_menu.close()

    @Slot(str,str,result=bool)
    def windowAction(self,key,action):
        return self.actionsAllowed and not self._panels_blocked and self.window_menu.perform(key,action)

    def status(self, power, links):
        if power != self.power or links != self.links:
            self.power, self.links = power, links
            self.statusChanged.emit()

    @Property(int, notify=statusChanged)
    def batteryLevel(self):
        return self.power[0]

    @Property(bool, notify=statusChanged)
    def charging(self):
        return self.power[1]

    @Property(bool, notify=statusChanged)
    def onAC(self):
        return self.power[2]

    @Property(str, notify=statusChanged)
    def networkKind(self):
        return self.links[0]

    @Property(str, notify=statusChanged)
    def networkLabel(self):
        return self.links[1]

    @Slot(result=bool)
    def networkSettings(self):
        return self.actionsAllowed and self.openConnectionSettings(QUrl("ms-settings:network-status"))

    @Slot(result=bool)
    def bluetoothSettings(self):
        return self.actionsAllowed and self.openConnectionSettings(QUrl("ms-settings:bluetooth"))

    @Property(int, notify=audioChanged)
    def volumeLevel(self):
        return self.audio[0]

    @Property(bool, notify=audioChanged)
    def volumeMuted(self):
        return self.audio[1]

    @Slot()
    def refreshVolume(self):
        state = read_output()
        if state != self.audio:
            self.audio = state
            self.audioChanged.emit()

    @Slot(result=bool)
    def soundSettings(self):
        return self.actionsAllowed and self.openSoundSettings(QUrl("ms-settings:sound"))

    @Property(str, notify=displayChanged)
    def displayMode(self):
        return label(self.mode)

    @Slot()
    def refreshDisplay(self):
        mode = self.read_display(self.parent(), QGuiApplication.primaryScreen())
        if mode != self.mode:
            self.mode = mode
            self.displayChanged.emit()

    @Slot(result=bool)
    def displaySettings(self):
        return self.actionsAllowed and self.openDisplaySettings(QUrl("ms-settings:display"))

    def update(self, state):
        if state != self.state:
            self.state = state
            self.changed.emit()

    @Property(str, notify=changed)
    def activeTitle(self):  # noqa: N802 - QML binding
        return self.state.app

    @Property(bool, notify=changed)
    def covered(self):
        return self.state.covered


class TopBars(QObject):
    def __init__(self, app, fixture=False, island_actions=None, bridge_factory=None, *, screens=None, work_area=None, reduced_motion=False, secondary_only=False):
        super().__init__(app)
        self.app = app
        self.fixture = fixture
        self.secondary_only = bool(secondary_only)
        self.reduced_motion = bool(reduced_motion)
        self.bridge_factory = bridge_factory
        self.island_actions = island_actions
        self.native = None if fixture else WindowsState()
        self.window_menu = WindowsMenu(self.native) if self.native else None
        self.entries = []
        self.reservations = TopReservations(app,self.native,self) if self.native and self.secondary_only and work_area is None else None
        self.screens = screens or app.screens
        self.work_area = work_area or (lambda screen: screen.availableGeometry())
        self.topology = QTimer(self, interval=0, singleShot=True)
        self.topology.timeout.connect(self.rebuild)
        app.screenAdded.connect(self.schedule_rebuild)
        app.screenRemoved.connect(self.schedule_rebuild)
        app.primaryScreenChanged.connect(self.schedule_rebuild)
        app.aboutToQuit.connect(self.close)
        self.rebuild()
        if not fixture:
            self.timer = QTimer(self, interval=750)
            self.timer.timeout.connect(self.refresh)
            self.timer.start()

    def dismiss_panels(self, *, except_view=None):
        for view, _, _, _ in self.entries:
            if view is not except_view and view.rootObject():
                QMetaObject.invokeMethod(view.rootObject(), "dismissPanels")

    def schedule_rebuild(self, *_):
        # Qt may announce several events per topology change. Work on its settled list.
        self.dismiss_panels()
        self.topology.start()

    def dispose(self, entry):
        view, bridge, screen, position = entry
        bridge.closeWindowMenu()
        if isValid(screen):
            for signal in (screen.availableGeometryChanged, screen.geometryChanged, screen.logicalDotsPerInchChanged):
                signal.disconnect(position)
        if self.reservations:
            self.reservations.remove(view)
        view.close()
        view.deleteLater()

    def close(self):
        self.topology.stop()
        self.dismiss_panels()
        for entry in self.entries:
            self.dispose(entry)
        self.entries.clear()
        if self.reservations:
            self.reservations.close()
            self.reservations = None

    def rebuild(self, *_):
        primary = self.app.primaryScreen() if self.secondary_only else None
        target = [s for s in self.screens() if isValid(s) and s != primary]
        if [entry[2] for entry in self.entries] != target:
            self.dismiss_panels()
        previously = {id(entry[2]): entry for entry in self.entries}
        kept = []
        for screen in target:
            entry = previously.pop(id(screen), None)
            if entry is not None:
                entry[3]()
                kept.append(entry)
            else:
                kept.append(self.create_bar(screen))
        for entry in previously.values():
            self.dispose(entry)
        self.entries = kept
        self.refresh()

    def create_bar(self, screen):
        view = QQuickView()
        view.setTitle("Dysland | Barra superior")
        view.setScreen(screen)
        view.setFlags(Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint |
                      Qt.WindowType.WindowStaysOnTopHint)
        view.setColor(QColor("transparent"))
        view.setResizeMode(QQuickView.ResizeMode.SizeRootObjectToView)
        bridge = self.bridge_factory(view) if self.bridge_factory else BarBridge(view,window_menu=self.window_menu)
        bridge.panelClaimed.connect(lambda v=view: self.dismiss_panels(except_view=v))
        view.rootContext().setContextProperty("shellBar", bridge)
        view.rootContext().setContextProperty("islandActions", self.island_actions)
        island = getattr(self.island_actions, "island", None)
        view.rootContext().setContextProperty("centralMedia", getattr(getattr(island, "state", None), "media", None))
        view.setSource(QUrl.fromLocalFile(str(Path(__file__).with_name("TopBar.qml"))))
        if view.status() != QQuickView.Status.Ready:
            view.deleteLater()
            raise RuntimeError("; ".join(e.toString() for e in view.errors()))

        view.rootObject().setProperty("reducedMotion", self.reduced_motion)
        last = None
        pending = None
        def commit_position():
            nonlocal last, pending
            if pending is None or not isValid(view) or not isValid(screen):
                return
            root=view.rootObject()
            if root is not None and not bool(root.property("allPanelsHidden")):
                return
            target,pending=pending,None
            last=target
            # Qt accepts DIPs here, including negative monitor origins.
            view.setGeometry(*target[:4])
            bridge.blockPanels(False)

        def position(*_):
            nonlocal last, pending
            if not isValid(screen) or not isValid(view):
                return
            area = self.work_area(screen)
            if area.isEmpty():
                return
            reserved = self.reservations.layout(view,screen) if self.reservations else None
            current = reserved or (area.x(), area.y(), area.width(), min(28, area.height()), screen.devicePixelRatio())
            if last is None:
                last=current
                view.setGeometry(*current[:4])
                return
            if current!=last or pending is not None:
                pending=current
                bridge.blockPanels(True)
                settle.start()

        settle=QTimer(view,interval=0,singleShot=True)
        settle.timeout.connect(commit_position)
        view.rootObject().allPanelsHiddenChanged.connect(settle.start)

        for signal in (screen.availableGeometryChanged, screen.geometryChanged, screen.logicalDotsPerInchChanged):
            signal.connect(position)
        position()
        view.winId()
        view.show()
        if self.reservations:
            self.reservations.register(view,position)
        return (view, bridge, screen, position)

    def refresh(self):
        if self.fixture:
            return
        windows, desktop = self.native.capture()
        power, links = battery(), network()
        for view, bridge, _, _ in self.entries:
            bridge.status(power, links)
            state = self.native.state(int(view.winId()), windows, desktop)
            self.apply(view, bridge, state)

    @staticmethod
    def apply(view, bridge, state):
        bridge.update(state)
        if view.isVisible() != (not state.fullscreen):
            if state.fullscreen and view.rootObject():
                QMetaObject.invokeMethod(view.rootObject(), 'dismissPanels')
            view.setVisible(not state.fullscreen)
