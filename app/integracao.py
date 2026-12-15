"""Luma desktop integration bench; only synthetic conversation when opted in."""
import argparse
import contextlib
import ctypes
import faulthandler
from html import escape
from http.server import ThreadingHTTPServer
import os
from pathlib import Path
import re
import sys
from threading import Thread

os.environ.setdefault('QT_QUICK_CONTROLS_STYLE','Basic')
os.environ.setdefault('QSG_RENDER_LOOP','basic')
from PySide6.QtCore import QObject, Property, QMetaObject, QPoint, QRect, QTimer, QUrl, Qt, Signal, Slot, QVariantAnimation, QEasingCurve
from PySide6.QtGui import QColor, QCursor, QRegion
from PySide6.QtQuick import QQuickView
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication
from shiboken6 import isValid
from island.host import IslandHost, IslandState
from topbar.host import TopBars
from topbar.geometry import covers_monitor

ROOT=Path(__file__).resolve().parent
sys.path.extend([str(ROOT/'Dock-Port'),str(ROOT/'conversa')])
from dock_candidate import Dock
from native_preview import Preview
from native_group_preview import GroupPreview
from pins import Pins
from search.win_search import Search
from agent_fixture_ui import Fixture
from agent_text import Conversation,LocalTextTransport
from agent_preview import compose

class Chat(QObject):
    changed=Signal()

    def __init__(self,session=None,parent=None):
        super().__init__(parent)
        self.session=session
        self.timer=QTimer(self,interval=35)
        self.timer.timeout.connect(self.poll)
        if session:
            self.timer.start()

    def poll(self):
        if self.session and self.session.poll():
            self.changed.emit()

    @Property(bool,constant=True)
    def enabled(self):
        return self.session is not None

    @Property(bool,notify=changed)
    def pending(self):
        return bool(self.session and self.session.pending)

    @Property(bool,notify=changed)
    def cancelling(self):
        return bool(self.session and self.session.cancelling)

    @Property(str,notify=changed)
    def label(self):
        return self.session.status if self.session else 'Agente ainda não conectado'

    @Property('QVariantList',notify=changed)
    def entries(self):
        if not self.session:
            return []
        entries=[]
        for role,text in self.session.messages:
            if role=='user':
                html=escape(text).replace('\n','<br>')
            else:
                html=re.sub(r'</?a\b[^>]*>','',compose(text),flags=re.I)
                def images(match):
                    source=match.group(1)
                    return match.group(0) if len(source)<256_000 and re.fullmatch(r'data:image/svg\+xml;base64,[A-Za-z0-9+/=]+',source) else ''
                html=re.sub(r'<img\s+src="([^"]+)"[^>]*>',images,html,flags=re.I)
            entries.append({'name':'Você' if role=='user' else 'Teste local','html':html})
        return entries

    @Slot(str,result=bool)
    def send(self,text):
        accepted=bool(self.session and self.session.submit(text))
        if accepted:
            self.changed.emit()
        return accepted

    @Slot()
    def cancel(self):
        if self.session and self.session.cancel():
            self.changed.emit()

class IslandActions(QObject):
    changed=Signal()

    def __init__(self,island,app):
        super().__init__(app)
        self.island=island
        island.root.islandExpandedChanged.connect(self.changed)

    @Property(bool,notify=changed)
    def expanded(self):
        return bool(self.island.root.property('islandExpanded'))

    @Slot()
    def toggle(self):
        root=self.island.root
        if not self.island.view.isVisible():
            return
        if self.expanded:
            QMetaObject.invokeMethod(root,'foldFromBar')
        else:
            self.island.view.raise_()
            self.island.view.requestActivate()
            QMetaObject.invokeMethod(root,'showConversation')

class Docks:
    def __init__(self,app,search,*,persist=True,dock_factory=None,group_backend=None,screens=None,work_area=None,preview_only=False,reduced_motion=False):
        self.app=app
        self.search=search
        self.dock_factory=dock_factory
        self.preview_only=preview_only
        self.reduced_motion=bool(reduced_motion)
        self.light_appearance=False
        self.group_backend=group_backend
        self.group_previews={}
        self.shelf_anim={}
        self.shelf_rest={}
        self.pins=Pins(Path(os.environ.get("LOCALAPPDATA", Path.home()))/"DyslandPC"/"dock-pins.json") if persist else None
        self.items=[]
        self.screens=screens or app.screens
        self.work_area=work_area or (lambda screen: screen.availableGeometry())
        self.topology=QTimer(app,interval=0,singleShot=True)
        self.topology.timeout.connect(self.rebuild)
        app.screenAdded.connect(self.schedule_rebuild)
        app.screenRemoved.connect(self.schedule_rebuild)
        app.primaryScreenChanged.connect(self.schedule_rebuild)
        self.rebuild()

    @staticmethod
    def dismissTransient(view,dock):
        dock.closePreview()
        if view.rootObject():
            QMetaObject.invokeMethod(view.rootObject(),'dismissTransient')

    def schedule_rebuild(self,*_):
        for view,dock,*_ in self.items:
            self.dismissTransient(view,dock)
        self.topology.start()

    def rebuild(self,*_):
        screens=[screen for screen in self.screens() if isValid(screen)]
        previous={id(entry[3]):entry for entry in self.items}
        surviving=[]
        for screen in screens:
            entry=previous.pop(id(screen),None)
            if entry is None:
                entry=self.create_dock(screen)
            else:
                entry[4]()
            surviving.append(entry)
        for entry in previous.values():
            self.dispose(entry)
        self.items=surviving

    def create_dock(self,screen):
        view=QQuickView()
        view.setTitle('Dysland Dock | integração')
        view.setFlags(Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint | Qt.WindowType.WindowStaysOnTopHint)
        view.setScreen(screen)
        view.setColor(QColor('transparent'))
        view.setResizeMode(QQuickView.ResizeMode.SizeRootObjectToView)
        dock=self.dock_factory(view) if self.dock_factory else Dock(view,pins=self.pins)
        preview=Preview()
        group_preview=GroupPreview(self.group_backend(screen) if self.group_backend else None,
                                   card_action=dock.contextWindowAction if dock.window_action else None)
        self.group_previews[view]=group_preview
        if dock.window_action is not None:
            dock.card_keys=group_preview.keyboard
        last=[None]
        def size(*_, w=view, s=screen, b=dock):
            if not isValid(s) or not isValid(w):
                return
            work=self.work_area(s)
            if work.isEmpty():
                return
            area=(work.x(),work.y(),work.width(),work.height(),s.devicePixelRatio())
            if last[0] is not None and last[0]!=area:
                self.dismissTransient(w,b)
            last[0]=area
            width=min(work.width(), max(240,len(b.windows)*48+60))
            height=min(88,work.height())
            # Keep the Windows reveal edge free when no bottom bar is reserving space.
            unreserved=abs(s.geometry().bottom()-work.bottom())<=2
            gap=min(12 if unreserved else 5,work.height()-height)
            self.shelf_rest[w]=(QRect(work.x()+(work.width()-width)//2,work.y()+work.height()-height-gap,width,height), s)
            root=w.rootObject()
            level=float(root.property('shelfReveal')) if root is not None else 1.
            self.place_reveal(w,level)
        def show(identity,x,y,w=view,p=preview,g=group_preview):
            anchor=w.mapToGlobal(QPoint(x,y))
            if g.card_action is not None:
                # Linux uses the same actionable card for single windows and groups.
                p.dismiss()
                g.open_group([identity],anchor,w.screen(),identity=identity)
            else:
                g.dismiss()
                hwnd,pid=map(int,identity.split(':'))
                p.open_preview(hwnd,pid,anchor,w.screen())
        dock.changed.connect(size)
        dock.preview_requested.connect(show)
        def show_group(members,x,y,w=view,g=group_preview,p=preview,b=dock):
            p.dismiss()
            ident=next((k for k,v in b.group_members.items() if v[0]==tuple(members)),'')
            g.open_group(members,w.mapToGlobal(QPoint(x,y)),w.screen(),identity=ident)
        dock.group_preview_requested.connect(show_group)
        dock.preview_dismissed.connect(group_preview.dismiss)
        dock.preview_dismissed.connect(preview.dismiss)
        dock.preview_navigation.connect(group_preview.navigate)
        dock.preview_leave.connect(group_preview.schedule_leave)
        dock.preview_leave.connect(preview.dismiss)
        dock.searchRequested.connect(lambda s=screen:self.search.show(s))
        for signal in (screen.availableGeometryChanged,screen.geometryChanged,screen.logicalDotsPerInchChanged):
            signal.connect(size)
        view.rootContext().setContextProperty('dockBridge',dock)
        view.setSource(QUrl.fromLocalFile(str(ROOT/'Dock-Port'/'Dock.qml')))
        if view.status()!=QQuickView.Status.Ready:
            raise RuntimeError('Dock QML did not load')

        size()
        view.rootObject().setProperty('actionsBlocked',self.preview_only)
        view.rootObject().setProperty('reducedMotion',self.reduced_motion)
        view.rootObject().setProperty('lightAppearance',self.light_appearance)
        view.show()
        return (view,dock,preview,screen,size)

    def set_light_appearance(self,enabled):
        self.light_appearance=bool(enabled)
        for view,*_ in self.items:
            view.rootObject().setProperty("lightAppearance",self.light_appearance)

    def place_reveal(self,view,level):
        rest=self.shelf_rest.get(view)
        if rest is None:return
        base,screen=rest
        if not isValid(screen):return
        bottom=screen.geometry().bottom()+1
        dy=round((max(base.height(),bottom-base.y())+3)*(1.-level))
        g=base.translated(0,dy)
        if view.geometry()!=g:view.setGeometry(g)
        # Don't let an animated dock spill onto a second monitor placed below.
        clipped=max(1,min(g.height(),bottom-g.y()))
        mask=QRegion() if clipped==g.height() else QRegion(0,0,g.width(),clipped)
        if view.mask()!=mask:view.setMask(mask)

    def rest_geometry(self,view):
        item=self.shelf_rest.get(view)
        return item[0] if item is not None else view.geometry()

    def reveal_target(self,view):
        return self.shelf_anim.get(view,(None,view.isVisible()))[1]

    def apply_visibility(self,view,shown):
        if self.reveal_target(view)==shown:
            return
        prior=self.shelf_anim.get(view,(None,False))[0]
        if prior is not None:
            prior.stop()
            prior.deleteLater()
        root=view.rootObject()
        if not shown:
            dock=next((b for w,b,*_ in self.items if w==view),None)
            if dock is not None:
                self.dismissTransient(view,dock)
        root.setProperty('dockInteractive',shown)
        end=1. if shown else 0.
        if self.reduced_motion:
            self.shelf_anim[view]=(None,shown)
            root.setProperty('shelfReveal',end)
            self.place_reveal(view,end)
            view.setVisible(shown)
            return
        if shown and not view.isVisible():
            root.setProperty('shelfReveal',0.)
            self.place_reveal(view,0.)
            view.show()
        level=float(root.property('shelfReveal'))
        anim=QVariantAnimation(view)
        self.shelf_anim[view]=(anim,shown)
        anim.setStartValue(level)
        anim.setEndValue(end)
        anim.setDuration(max(75,round((330 if shown else 245)*abs(end-level))))
        anim.setEasingCurve(QEasingCurve.Type.OutCubic if shown else QEasingCurve.Type.InOutSine)
        def step(value):
            number=float(value)
            root.setProperty('shelfReveal',number)
            self.place_reveal(view,number)
        anim.valueChanged.connect(step)
        def end_motion():
            if self.shelf_anim.get(view,(None,False))[0] is anim:
                self.shelf_anim[view]=(None,shown)
                view.setVisible(shown)
            anim.deleteLater()
        anim.finished.connect(end_motion)
        anim.start()

    def dispose(self,entry):
        view,dock,preview,screen,size=entry
        self.shelf_rest.pop(view,None)
        anim=self.shelf_anim.pop(view,(None,False))[0]
        if anim is not None:
            anim.stop()
            anim.deleteLater()
        self.dismissTransient(view,dock)
        if isValid(screen):
            for signal in (screen.availableGeometryChanged,screen.geometryChanged,screen.logicalDotsPerInchChanged):
                signal.disconnect(size)
        dock.timer.stop()
        dock.card_keys=None
        preview.close()
        self.group_previews.pop(view).close()
        view.close()
        view.setSource(QUrl())
        view.deleteLater()

    def close(self):
        self.topology.stop()
        for entry in self.items:
            self.dispose(entry)
        self.items.clear()

def decide_visibility(*, fullscreen, maximized, edge, over, already, desktop):
    if fullscreen and not desktop:
        return False, False
    return True, desktop or not maximized or edge or (already and over)

def monitor_for_screen(screen,monitors):
    # Qt may expose a friendly monitor name. On Windows Qt retains the
    # native monitor origin even when its logical size is scaled by DPI.
    exact=monitors.get(screen.name().casefold())
    if exact:
        return exact
    g=screen.geometry()
    matches=[(h,box) for h,box in monitors.values() if (box.left,box.top)==(g.x(),g.y())]
    return matches[0] if len(matches)==1 else None

class ForegroundPolicy(QObject):
    """No space reservation or Explorer changes; auto-hide on a covered screen."""
    def __init__(self,app,bars,docks,island):
        super().__init__(app)
        self.app=app
        self.native=bars.native
        self.bars=bars
        self.docks=docks
        self.island=island
        self.timer=QTimer(self,interval=125)
        self.timer.timeout.connect(self.refresh)
        self.timer.start()

    def refresh(self):
        windows,desktop=self.native.capture()
        cursor=QCursor.pos()
        monitors=self.native.display_monitors()
        for view,_,preview,screen,_ in self.docks.items:
            display=monitor_for_screen(screen,monitors)
            if display is None:
                self.docks.apply_visibility(view,True)
                continue
            monitor,box=display
            own=[w for w in windows if w.monitor==int(monitor)]
            full=any(w.foreground and not w.maximized and covers_monitor(w.box,box) for w in own)
            maximized=any(w.maximized for w in own)
            bottom=screen.geometry().bottom()
            dock=self.docks.rest_geometry(view)
            edge=(dock.left()<=cursor.x()<=dock.right() and bottom-9<=cursor.y()<=bottom)
            over=(dock.left()<=cursor.x()<=dock.right() and dock.top()<=cursor.y()<=bottom)
            island_shown,dock_shown=decide_visibility(fullscreen=full,maximized=maximized,
                                                    edge=edge,over=over,already=self.docks.reveal_target(view),desktop=desktop)
            self.docks.apply_visibility(view,dock_shown)
            if screen==self.app.primaryScreen() and self.island.view.isVisible()!=island_shown:
                self.island.view.setVisible(island_shown)

@contextlib.contextmanager
def conversation(enabled):
    if not enabled:
        yield None
        return
    with ThreadingHTTPServer(('127.0.0.1',0),Fixture) as server:
        server.daemon_threads=True
        thread=Thread(target=server.serve_forever,daemon=True)
        thread.start()
        chat=Conversation(LocalTextTransport(server.server_port))
        try:
            yield chat
        finally:
            chat.close()
            server.shutdown()
            thread.join(2)

def smoke(app,docks,bars,island,chat,search,opened):
    screens=app.screens()
    assert len(screens)>=1 and len(docks.items)==len(bars.entries)==len(screens)
    assert all(dock.windows[0]['id']=='files' and view.isVisible() for view,dock,*_ in docks.items)
    for dock_view,_,_,screen,_ in docks.items:
        assert screen.availableGeometry().contains(dock_view.geometry())
    for bar_view,_,screen,_ in bars.entries:
        assert screen.availableGeometry().contains(bar_view.geometry())
        root=bar_view.rootObject()
        clock=root.findChild(QObject,'clockButton')
        assert clock is not None and QMetaObject.invokeMethod(clock,'click')
        QTest.qWait(140)
        assert root.property('calendarVisible') and 0<root.property('calendarWidth')<=bar_view.width()
        assert QMetaObject.invokeMethod(clock,'click')
        QTest.qWait(170)
        assert not root.property('calendarVisible')
        eyes=root.findChild(QObject,'assistantButton')
        assert eyes is not None and eyes.property('visible') and QMetaObject.invokeMethod(eyes,'click')
        QTest.qWait(390)
        assert island.root.property('islandExpanded')
        assert QMetaObject.invokeMethod(eyes,'click')
        QTest.qWait(390)
        assert not island.root.property('islandExpanded')
    assert decide_visibility(fullscreen=True,maximized=False,edge=True,over=True,already=True,desktop=False)==(False,False)
    assert decide_visibility(fullscreen=False,maximized=True,edge=True,over=False,already=False,desktop=False)==(True,True)
    assert decide_visibility(fullscreen=False,maximized=True,edge=False,over=True,already=False,desktop=False)==(True,False)
    assert decide_visibility(fullscreen=False,maximized=True,edge=False,over=True,already=True,desktop=False)==(True,True)
    assert decide_visibility(fullscreen=False,maximized=True,edge=False,over=False,already=False,desktop=True)==(True,True)
    assert QMetaObject.invokeMethod(island.root,'showConversation')
    QTest.qWait(550)
    entry=island.root.findChild(QObject,'messageEntry')
    assert entry is not None and island.root.property('islandExpanded')
    island.view.requestActivate()
    entry.forceActiveFocus()
    QTest.qWait(60)
    entry.setProperty('text',' ')
    QTest.keyClick(island.view,Qt.Key.Key_Return)
    assert entry.property('text')==' ' and chat.entries==[]
    entry.setProperty('text','<b>Olha</b>')
    QTest.keyClick(island.view,Qt.Key.Key_Return)
    for _ in range(60):
        if len(chat.entries)==2:
            break
        QTest.qWait(25)
    assert entry.property('text')=='' and len(chat.entries)==2 and '&lt;b&gt;' in chat.entries[0]['html']
    assert '<b>Resposta da bancada:</b>' in chat.entries[1]['html']
    assert island.view.isVisible() and island.view.width()>0
    # Synthetic media only: exercise original QML controls to the local queue without dispatch.
    bridge=island.state.media
    bridge._receive(dict(title='Faixa de ensaio',artist='Fixture',playing=True,duration=160,position=40,
                         canPlayPause=True,canPrevious=True,canNext=False),'Fixture only')
    assert QMetaObject.invokeMethod(island.root,'showMedia')
    QTest.qWait(280)
    player=island.root.findChild(QObject,'islandSharedPlayer')
    assert player is not None and player.property('visible')
    player.commandRequested.emit('play_pause')
    assert bridge._commands.get_nowait().action=='play_pause'
    bridge._done()
    player.commandRequested.emit('next')
    assert bridge._commands.empty()
    bridge._receive({},'')
    assert not bridge.command('play_pause')
    for dock_view,dock,_,screen,_ in docks.items:
        assert dock.openWindow('search')
        QTest.qWait(100)
        assert search.view.isVisible() and screen.availableGeometry().contains(search.view.geometry()), (search.view.isVisible(),search.view.geometry(),screen.availableGeometry())
        query=search.root.findChild(QObject,'lumaSearchQuery')
        assert query is not None
        assert search.finder._apps
        explorer=next(i for i in search.finder._apps if i['id']=='Microsoft.Windows.Explorer')
        query.setProperty('text','zz_luma_unmatched_20261212')
        QTest.qWait(50)
        assert len(search.finder.rows)==0
        query.setProperty('text',explorer['title'])
        QTest.qWait(50)
        search_list=search.root.findChild(QObject,'lumaSearchResults')
        index=next(i for i,x in enumerate(search.finder.rows) if x['id']==explorer['id'])
        search_list.setProperty('currentIndex',index)
        query.forceActiveFocus()
        QTest.keyClick(search.view,Qt.Key.Key_Return)
        QTest.qWait(150)
        assert not search.view.isVisible() and opened[-1]==explorer['id']
    assert len(opened)==len(screens)
    print(f'LUMA_INTEGRATED_NATIVE_OK DISPLAYS={len(screens)} DOCK={len(docks.items)} BAR={len(bars.entries)} ISLAND_INLINE_LOOPBACK=1 EYES_BUTTON_BOTH_DISPLAYS=1 SEARCH_START_CATALOG_ENTER_BOTH=1',flush=True)

def main():
    p=argparse.ArgumentParser()
    p.add_argument('--smoke',action='store_true')
    p.add_argument('--fixture-local',action='store_true')
    args=p.parse_args()
    if args.smoke: faulthandler.dump_traceback_later(30,exit=True)
    app=QApplication([])
    with conversation(args.smoke or args.fixture_local) as session:
        chat=Chat(session,app)
        opened=[]
        from island.motion_preference import reduced_motion_enabled
        reduced=reduced_motion_enabled(fixture=args.smoke)
        search=Search(app,reduced,opener=lambda ident:(opened.append(ident) or True)) if args.smoke else Search(app,reduced)
        docks=Docks(app,search,persist=not args.smoke,reduced_motion=reduced)
        island=IslandHost(app,state=IslandState(reduced=reduced,fixture=False,media=not args.smoke),top_offset=28,chat=chat)
        bars=TopBars(app,island_actions=IslandActions(island,app),reduced_motion=reduced)
        policy=None
        if not args.smoke:
            policy=ForegroundPolicy(app,bars,docks,island)
            island.view.setTitle('Dysland Ilha | bancada de integração')
        try:
            if args.smoke:
                def run_smoke():
                    try:
                        smoke(app,docks,bars,island,chat,search,opened)
                    except Exception:
                        import traceback
                        traceback.print_exc()
                        app.exit(2)
                    else:
                        app.exit(0)
                def prepare():
                    search.finder.refresh()
                    def when_ready():
                        if search.finder._loading:
                            QTimer.singleShot(150,when_ready)
                        elif not search.finder._apps:
                            print('START_CATALOG_UNAVAILABLE',flush=True)
                            app.exit(2)
                        else:
                            QTimer.singleShot(100,run_smoke)
                    when_ready()
                QTimer.singleShot(100,prepare)
                QTimer.singleShot(27000,lambda:app.exit(3))
                return app.exec()
            return app.exec()
        finally:
            chat.timer.stop()
            if policy:
                policy.timer.stop()
            island.view.close()
            island.view.setSource(QUrl())
            island.state.controlSystem.close()
            island.state.media.close()
            bars.close()
            docks.close()
            search.close()
            faulthandler.cancel_dump_traceback_later()

if __name__=='__main__':
    if not (ROOT/'test_third_copy.py').is_file():
        sys.exit('Use Luma-Previa.ps1 ou launch_preview.py; a arvore empacotada nao inclui os testes de engenharia.')
    if sys.argv[1:]==['--fixture-dock-topology']:
        from test_dock_topology import run
    elif sys.argv[1:]==['--fixture-topology']:
        from test_topbar_topology import run
    else:
        from test_third_copy import run
    sys.exit(run())
