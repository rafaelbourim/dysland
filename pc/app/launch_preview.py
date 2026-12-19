"""Opt-in Windows launch path for the isolated Dock, TopBar and Island preview."""
import argparse
import ctypes as c
from ctypes import wintypes as w
from contextlib import ExitStack
from importlib import metadata
import json
import os
from pathlib import Path
import struct
import sys

ROOT=Path(__file__).resolve().parent
REQUIRED=('integracao.py','adapter.py','Dock-Port/Dock.qml','rbglass/RBLiquidGlass.frag.qsb','rbglass/RBSoften.frag.qsb',
          'topbar/TopBar.qml','island/Island.qml',
          'monitor-fixture.json')
QT_VERSION='6.12.0'

def preflight():
    if sys.platform!='win32':
        raise RuntimeError('A pre-visualizacao precisa do Windows.')
    if sys.version_info[:2]!=(3,13) or struct.calcsize('P')!=8:
        raise RuntimeError('Use o runtime validado: CPython 3.13 de 64 bits.')
    for name in REQUIRED:
        if not (ROOT/name).is_file():raise RuntimeError(f'Arquivo ausente: {name}')
    for dist in ('PySide6-Essentials','shiboken6'):
        if metadata.version(dist)!=QT_VERSION:raise RuntimeError(f'{dist} precisa ser {QT_VERSION}.')
    from PySide6.QtCore import QLibraryInfo,qVersion
    from PySide6.QtQuick import QQuickView
    from PySide6.QtWidgets import QApplication
    directory=Path(QLibraryInfo.path(QLibraryInfo.LibraryPath.PluginsPath))
    if qVersion()!=QT_VERSION or not (directory/'platforms'/'qwindows.dll').is_file():
        raise RuntimeError('Plugin Qt Windows ausente ou incompatível.')
    return dict(platform='win32',python='.'.join(str(x) for x in sys.version_info[:3]),
                python_bits=64,qt=qVersion(),windows_plugin=True,windows_opened=False,
                runtime_embedded=False,app_data_used=False)

def unlocked_desktop():
    from adapter import bind
    user=c.WinDLL('user32',use_last_error=True)
    open_=bind(user,'OpenInputDesktop',w.HANDLE,w.DWORD,w.BOOL,w.DWORD)
    close=bind(user,'CloseDesktop',w.BOOL,w.HANDLE)
    info=bind(user,'GetUserObjectInformationW',w.BOOL,w.HANDLE,c.c_int,c.c_void_p,w.DWORD,c.POINTER(w.DWORD))
    h=open_(0,False,1)
    if not h:return False
    try:
        b=c.create_unicode_buffer(128);length=w.DWORD()
        return bool(info(h,2,b,c.sizeof(b),c.byref(length)) and b.value.casefold()=='default')
    finally:close(h)

def verify_media_ui(island, state, QMetaObject, QObject, QTest):
    root = island.root
    assert root.property('hasMedia')
    entry = root.findChild(QObject, 'openIslandCompactMedia')
    assert entry is not None and entry.property('visible')
    assert QMetaObject.invokeMethod(entry, 'click')
    QTest.qWait(440)
    assert root.property('islandExpanded') and root.property('mediaPage')
    assert root.findChild(QObject, 'islandSharedPlayer').property('visible')
    label = root.findChild(QObject, 'mediaReadOnlyState')
    assert '0:42 / 3:14' in label.property('text')
    from PySide6.QtCore import Q_ARG
    picker = root.findChild(QObject, 'islandFixturePlayerPicker')
    for _ in range(20):
        if picker.property('visible'):
            break
        QTest.qWait(25)
    assert picker.property('visible') and picker.property('count') == 3, (
        picker.property('visible'), picker.property('count'), root.property('moving'), state.media.fixturePlayerRows)
    assert picker.property('currentText') == 'Player do sistema'
    assert QMetaObject.invokeMethod(picker, 'activated', Q_ARG(int, 2))
    QTest.qWait(35)
    assert root.property('mediaPage') and '0:09 / 1:30' in label.property('text')
    assert picker.property('currentText') == 'Player B'
    assert state.media.snapshot['title'] == 'Faixa de ensaio B'
    assert QMetaObject.invokeMethod(picker, 'activated', Q_ARG(int, 0))
    QTest.qWait(25)
    assert picker.property('currentText') == 'Player do sistema'
    assert '0:42 / 3:14' in label.property('text')
    assert QMetaObject.invokeMethod(picker, 'activated', Q_ARG(int, 2))
    QTest.qWait(70)
    seek = root.findChild(QObject, 'islandMediaSeek')
    assert seek is not None and seek.property('visible') and seek.property('enabled')
    from PySide6.QtCore import Qt
    seek.forceActiveFocus()
    QTest.keyClick(island.view, Qt.Key.Key_Right)
    QTest.qWait(150)
    assert state.media.snapshot['position'] == 14, (state.media.snapshot['position'], seek.property('value'), seek.property('activeFocus'))
    assert not state.media.seek(91)
    stale = state.media.revision
    assert QMetaObject.invokeMethod(picker, 'activated', Q_ARG(int, 0))
    QTest.qWait(70)
    assert state.media.snapshot['position'] == 42
    assert not state.media.seekForRevision(20, stale)
    print('SEEK_UI_OK keyboard + bounds + fixture player B', flush=True)
    from island.audio_mixer import Session
    from PySide6.QtQuick import QQuickItem
    def wait(pred):
        for _ in range(60):
            if pred(): return True
            QTest.qWait(20)
        return False
    start = root.findChild(QObject,'islandOpenAudioMixer')
    assert start.property('visible') and QMetaObject.invokeMethod(start,'click')
    panel = root.findChild(QObject,'islandAudioMixerPanel')
    assert panel.property('visible') and wait(lambda: len(state.mixer.rows)==2 and not state.mixer.busy)
    a,b = state.mixer.rows
    assert not state.mixer.setVolume(a['token'], float('nan'))
    assert not state.mixer.setVolume(a['token'], 1.5)
    def visual(item, name):
        if item.objectName() == name: return item
        for child in item.childItems():
            result = visual(child,name)
            if result is not None: return result
    level = visual(panel,'islandMixerVolume')
    assert level is not None
    level.forceActiveFocus()
    QTest.keyClick(island.view, Qt.Key.Key_Right)
    assert wait(lambda: abs(state.mixer.rows[0]['volume'] - (a['volume']+.05)) < .02 and not state.mixer.busy)
    assert state.mixer.rows[1]['volume'] == b['volume']
    mute = visual(panel,'islandMixerMute')
    assert QMetaObject.invokeMethod(mute,'click')
    assert wait(lambda: state.mixer.rows[0]['muted'] and not state.mixer.busy)
    assert not state.mixer.rows[1]['muted']
    select_output = root.findChild(QObject,'islandMixerOutputPicker')
    assert select_output.property('count')==3
    state.mixer._backend.rows.append(Session(('other','c'),'Saida B',.42,False))
    assert QMetaObject.invokeMethod(select_output,'activated', Q_ARG(int, 2))
    assert wait(lambda: len(state.mixer.rows)==1 and not state.mixer.busy)
    assert state.mixer.rows[0]['name']=='Saida B'
    assert not state.mixer.setMuted(a['token'],True)
    token_other = next(o['token'] for o in state.mixer.outputs if o['selected'])
    catalog = state.mixer._backend.outputs
    state.mixer._backend.outputs = lambda: [o for o in catalog() if o.key!='other']
    state.mixer.refresh()
    assert wait(lambda: len(state.mixer.outputs)==1 and not state.mixer.busy)
    assert not state.mixer.selectOutput(token_other)
    assert select_output.property('currentIndex')==0
    state.mixer._backend.outputs = catalog
    state.mixer.refresh()
    assert wait(lambda: len(state.mixer.rows)==2 and len(state.mixer.outputs)==2 and not state.mixer.busy)
    assert not state.mixer.selectOutput(token_other)
    print('OUTPUT_HOTPLUG_FIXTURE_OK removed_output_refused=1 restore_default=1 no_stale_reactivation=1',flush=True)
    a,b=state.mixer.rows
    opened = []
    state.mixer._open_url = lambda url: opened.append(url.toString()) or True
    state.mixer.outputsChanged.emit()
    windows = root.findChild(QObject,'islandMixerOpenWindowsSettings')
    assert windows.property('visible') and QMetaObject.invokeMethod(windows,'click')
    assert opened==['ms-settings:apps-volume']
    print('OUTPUTS_UI_OK filter_only=1 old_token_rejected=1 settings_handoff_stub=1',flush=True)
    state.mixer._backend.rows = [Session(('test','new'), a['name'], .35, False)]
    assert state.mixer.setVolume(a['token'],.24)
    assert wait(lambda: len(state.mixer.rows)==1 and not state.mixer.busy)
    assert state.mixer.rows[0]['volume']==.35 and not state.mixer.setMuted(a['token'],True)
    assert state.mixer.status
    close = root.findChild(QObject,'islandCloseAudioMixer')
    assert QMetaObject.invokeMethod(close,'click')
    assert not panel.property('visible') and root.property('mediaPage')
    assert not state.mixer.rows
    print('MIXER_UI_OK keyboard_volume=1 mute=1 peer_unchanged=1 stale_endpoint_rejected=1 range=1',flush=True)

    assert not state.media.command('play_pause')
    print('PLAYER_PICKER_UI_OK two_fixtures=1 restored_default=1 live_controls=0', flush=True)
    state.media.sample.emit({}, '')
    QTest.qWait(440)
    assert not root.property('hasMedia') and not root.property('mediaPage')
    assert root.property('islandExpanded')
    stand = root.findChild(QObject,'islandOpenMixerWithoutPlayer')
    assert stand.property('visible') and QMetaObject.invokeMethod(stand,'click')
    assert panel.property('visible') and wait(lambda: len(state.mixer.rows)==1)
    assert QMetaObject.invokeMethod(close,'click') and not root.property('mediaPage')
    print('MIXER_WITHOUT_PLAYER_OK',flush=True)
    fold = root.findChild(QObject, 'foldIsland')
    assert QMetaObject.invokeMethod(fold, 'click')
    QTest.qWait(440)
    assert not root.property('islandExpanded')
    print('MEDIA_UI_OK active-paused-empty; fixture only; real playback disabled', flush=True)


def preview(verify=False,seconds=90, media_fixture=False, media_native=False, media_read=False):
    # Explicit Qt backend; callers cannot accidentally turn the test into a live session.
    os.chdir(ROOT)
    os.environ['QT_QPA_PLATFORM']='offscreen:configfile=monitor-fixture.json' if verify else 'windows'
    if verify:os.environ['QT_QUICK_BACKEND']='software'
    from PySide6.QtCore import QObject, QMetaObject, QTimer, QLockFile
    from PySide6.QtTest import QTest
    from PySide6.QtWidgets import QApplication,QWidget,QLabel,QPushButton,QVBoxLayout
    from types import SimpleNamespace
    from integracao import Chat,Docks,Dock,IslandActions,IslandHost,IslandState
    from topbar.host import TopBars,BarBridge
    from island.motion_preference import reduced_motion_enabled
    if not verify and not unlocked_desktop():raise RuntimeError('Nenhum desktop Windows desbloqueado para esta prévia.')
    app=QApplication([])
    assert app.platformName()==('offscreen' if verify else 'windows')
    app.setQuitOnLastWindowClosed(False)
    with ExitStack() as done:
        if not verify:
            lock=QLockFile(str(ROOT/'preview-local.lock'))
            if not lock.tryLock(0):raise RuntimeError('Uma prévia deste candidato já está ativa.')
            done.callback(lock.unlock)
        unavailable=lambda *_:None
        chat=Chat(None,app)
        def create_dock(view):
            dock=Dock(view,fixture=True)
            dock.timer.stop()
            return dock
        reduced=reduced_motion_enabled(fixture=verify)
        docks=Docks(app,SimpleNamespace(show=unavailable),persist=False,dock_factory=create_dock,preview_only=True,reduced_motion=reduced)
        done.callback(docks.close)
        planner = None
        if media_fixture:
            from tempfile import TemporaryDirectory
            from planner_qa import seed
            planner = Path(done.enter_context(TemporaryDirectory(prefix='luma-planner-qa-')))
            seed(planner)
        elif media_native:
            planner = ROOT/'planner-local-candidate'
        state=IslandState(eq_fixture=media_fixture,recorder=(planner/"recordings") if media_fixture else None,planner=planner,reduced=reduced,fixture=True,media=media_fixture or media_native or media_read,media_fixture=not (media_native or media_read), mixer_mode="fixture" if media_fixture else "read" if media_read else "native" if media_native else "disabled")
        done.callback(state.controlSystem.close)
        done.callback(state.media.close)
        done.callback(state.mixer.close)
        done.callback(state.recorder.close)
        if state.agenda: done.callback(state.agenda.close)
        island=IslandHost(app,state=state,top_offset=28,chat=chat)
        done.callback(island.view.close)
        bars=TopBars(app,fixture=True,island_actions=IslandActions(island,app),reduced_motion=reduced,
                     bridge_factory=lambda view:BarBridge(view,actions_allowed=False))
        done.callback(bars.close)
        panel=QWidget()
        panel.setWindowTitle('Prévia local do Luma (não instalada)')
        layout=QVBoxLayout(panel)
        notice=QLabel('Prévia local: Dock, barra e Ilha.\nSem agente conectado, mídia, apps do Dock ou ações do Windows.\nTemporizadores duram apenas nesta sessão.')
        if media_native or media_read:
            notice.setText('Previa local do Luma. Midia do Windows ligada apenas nesta janela. Controles afetam o player selecionado. Sem agente, sem acoes do Dock e sem instalacao.')
        notice.setWordWrap(True)
        theme_button=QPushButton('Dock claro')
        theme_button.setCheckable(True)
        theme_button.toggled.connect(docks.set_light_appearance)
        theme_button.setChecked(True)
        layout.addWidget(theme_button)
        close_button=QPushButton('Encerrar prévia')
        close_button.clicked.connect(panel.close)
        layout.addWidget(notice);layout.addWidget(close_button)
        panel.resize(348,164)
        panel.destroyed.connect(app.quit)
        class QuitWhenClosed(QObject):
            def eventFilter(self,obj,event):
                from PySide6.QtCore import QEvent
                if event.type()==QEvent.Type.Close:
                    QTimer.singleShot(0,app.quit)
                return False
        hook=QuitWhenClosed(panel);panel.installEventFilter(hook)
        panel.show()
        done.callback(panel.close)
        if verify:
            assert len(docks.items)==len(bars.entries)==len(app.screens())==2
            assert chat.enabled is False and not chat.entries
            from PySide6.QtGui import QColor
            def plate_color(view):
                plate=view.rootObject().findChild(QObject,'dockPlateFill')
                assert plate is not None
                return plate.property('color')
            for light in (True,False,True):
                theme_button.setChecked(light)
                assert all(v.rootObject().property('lightAppearance')==light for v,*_ in docks.items)
                check=QColor('#d9eef2f7' if light else '#c2151924')
                assert all(plate_color(v)==check for v,*_ in docks.items)
            print('DOCK_THEME_TEST_OK both_screens=1 switch=light-dark-light disabled_apps=1',flush=True)
            assert all(dock.fixture and view.rootObject().property('actionsBlocked')
                       and not dock.openWindow('files') and dock.pins is None for view,dock,*_ in docks.items)
            for view,bridge,_,_ in bars.entries:
                root=view.rootObject()
                eye=root.findChild(QObject,'assistantButton')
                assert not bridge.actionsAllowed and not bridge.openWindowMenu()
                assert not bridge.soundSettings() and not bridge.displaySettings()
                assert not root.findChild(QObject,'windowsButton').property('enabled')
                assert QMetaObject.invokeMethod(eye,'click')
                QTest.qWait(440)
                assert island.root.property('islandExpanded')
                assert QMetaObject.invokeMethod(eye,'click')
                QTest.qWait(440)
                assert not island.root.property('islandExpanded')
            if media_fixture:
                verify_media_ui(island, state, QMetaObject, QObject, QTest)
                from planner_qa import verify as verify_planner
                verify_planner(island,state,QMetaObject,QObject,QTest,planner)
                from recorder_qa import verify as verify_recorder
                verify_recorder(island,state,QMetaObject,QObject,QTest,planner/"recordings")
                from equalizer_qa import verify as verify_eq
                verify_eq(island,state,QMetaObject,QObject,QTest,planner)
            if media_read:
                for _ in range(26):
                    if state.media.snapshot.get("title"):break
                    QTest.qWait(200)
                assert state.media.snapshot.get("title"), "No native player became visible"
                assert QMetaObject.invokeMethod(island.root,'showMedia')
                QTest.qWait(440)
                seek = island.root.findChild(QObject,'islandMediaSeek')
                assert island.root.property('mediaPage') and state.media.fixturePlayerRows
                for _ in range(24):
                    expected=bool(state.media.snapshot.get('canSeek'))
                    if not island.root.property('moving') and bool(seek.property('visible')) == expected:break
                    QTest.qWait(50)
                assert bool(seek.property('visible')) == expected, (bool(seek.property('visible')),expected,island.root.property('moving'),island.root.property('islandExpanded'),island.root.property('mediaPage'))
                print('NATIVE_ISLAND_SNAPSHOT_OK media_controls=%s seek=%s personal_commands=0' % (
                    bool(state.media.snapshot.get('canPlayPause')),bool(seek.property('visible'))),flush=True)
            QTimer.singleShot(0,close_button.click)
        else:
            QTimer.singleShot(seconds*1000,panel.close)
        code=app.exec()
    assert not docks.items and not bars.entries and not island.view.isVisible()
    print('PREVIEW_CLOSED mode='+('verify-offscreen' if verify else 'opt-in-windows')+
          f' status={code} agent=disabled media={"native-read-test" if media_read else "native-opt-in" if media_native else "fixture" if media_fixture else "disabled"} app_pins=disabled real_system_actions=disabled',flush=True)
    return code

def main():
    p=argparse.ArgumentParser(description=__doc__)
    g=p.add_mutually_exclusive_group()
    g.add_argument('--preflight',action='store_true')
    g.add_argument('--verify',action='store_true')
    g.add_argument('--verify-media',action='store_true',
                   help='Verifica a integracao de midia com faixas ficticias, sem ler o player real.')
    g.add_argument('--verify-native-read',action='store_true')
    g.add_argument('--preview',action='store_true')
    p.add_argument('--enable-media',action='store_true',help='Ativa os controles locais de players do Windows nesta previa.')
    p.add_argument('--confirm-local-preview',action='store_true')
    p.add_argument('--seconds',type=int,default=90)
    args=p.parse_args()
    if args.preview!=args.confirm_local_preview:
        p.error('O modo nativo exige --preview --confirm-local-preview juntos.')
    if args.enable_media and not args.preview:
        p.error('--enable-media exige --preview --confirm-local-preview.')
    if not 15<=args.seconds<=180:
        p.error('--seconds precisa estar entre 15 e 180.')
    try:
        state=preflight()
        if not (args.verify or args.verify_media or args.verify_native_read or args.preview):
            print(json.dumps(state))
            return 0
        if args.verify_media or args.verify_native_read or args.enable_media:
            from winrt.windows.media.control import GlobalSystemMediaTransportControlsSession as Native
            assert hasattr(Native, 'try_toggle_play_pause_async')
            assert hasattr(Native, 'try_change_playback_position_async')
        return preview(args.verify or args.verify_media or args.verify_native_read, args.seconds, media_fixture=args.verify_media,media_native=args.enable_media,media_read=args.verify_native_read)
    except (RuntimeError,metadata.PackageNotFoundError,ImportError) as exc:
        print(f'PREVIEW_BLOCKED: {exc}',file=sys.stderr)
        return 2

if __name__=='__main__':
    sys.exit(main())
