"""Permanent per-user Luma desktop. No test fixtures, time limit or system-shell replacement."""
import os, sys, traceback, subprocess
from pathlib import Path
from contextlib import ExitStack, redirect_stderr, redirect_stdout

ROOT=Path(__file__).resolve().parent
APP=ROOT/'app'
DATA=Path(os.environ.get('LOCALAPPDATA', Path.home()))/'DyslandPC'
sys.dont_write_bytecode=True
sys.path.insert(0,str(APP))
os.chdir(APP)

def main(probe=False):
    if probe:
        os.environ['QT_QPA_PLATFORM']='offscreen:configfile=monitor-fixture.json'
        os.environ['QT_QUICK_BACKEND']='software'
    else:
        os.environ['QT_QPA_PLATFORM']='windows'
    from launch_preview import preflight, unlocked_desktop
    from integracao import Chat, Docks, ForegroundPolicy, IslandActions, IslandHost, IslandState, Search, TopBars
    from island.motion_preference import reduced_motion_enabled
    from PySide6.QtCore import QLockFile,QTimer
    from PySide6.QtWidgets import QApplication,QSystemTrayIcon,QMenu,QStyle
    from winreg import OpenKey, QueryValueEx, HKEY_CURRENT_USER
    preflight()
    if not probe and not unlocked_desktop():
        return 3
    app=QApplication([])
    from rbglass import register_glass
    register_glass()
    app.setApplicationName('Dysland PC')
    app.setQuitOnLastWindowClosed(False)
    with ExitStack() as close:
        if not probe:
            lock=QLockFile(str(DATA/'desktop.lock'))
            if not lock.tryLock(0):
                return 0
            close.callback(lock.unlock)
        reduced=reduced_motion_enabled(fixture=probe)
        search=Search(app,reduced)
        close.callback(search.close)
        docks=Docks(app,search,persist=not probe,reduced_motion=reduced)
        close.callback(docks.close)
        if not docks.items:
            raise RuntimeError('Nenhum Dock inicializado.')
        chat=Chat(None,app)
        close.callback(chat.timer.stop)
        state=IslandState(reduced=reduced,fixture=probe,media=not probe,planner=(DATA if not probe else None),
                          eq_folder=DATA,mixer_mode='disabled' if probe else 'native',eq_fixture=probe)
        for bridge in (state.controlSystem,state.media,state.mixer,state.recorder,state.agenda):
            if bridge:
                close.callback(bridge.close)
        island=IslandHost(app,state=state,top_offset=28,chat=chat)
        close.callback(island.view.close)
        island.view.setTitle('Dysland Ilha')
        bars=TopBars(app,fixture=probe,island_actions=IslandActions(island,app),reduced_motion=reduced,secondary_only=True)
        close.callback(bars.close)
        expected_bars={id(entry[3]) for entry in docks.items if entry[3]!=app.primaryScreen()}
        if {id(entry[2]) for entry in bars.entries}!=expected_bars or not island.view.rootObject():
            raise RuntimeError('Ilha, Dock ou barra nao inicializados.')
        def sync_theme():
            try:
                with OpenKey(HKEY_CURRENT_USER,r'Software\Microsoft\Windows\CurrentVersion\Themes\Personalize') as k:
                    light=bool(QueryValueEx(k,'AppsUseLightTheme')[0])
            except OSError:
                light=True
            if light!=getattr(sync_theme,'last',None):
                docks.set_light_appearance(light)
                sync_theme.last=light
        sync_theme()
        if probe:
            print(f'DYSLAND_PC_INIT_OK docks={len(docks.items)} bars={len(bars.entries)} eq={state.equalizer.available}',flush=True)
            return 0
        theme=QTimer(app,interval=1700)
        theme.timeout.connect(sync_theme)
        theme.start()
        close.callback(theme.stop)
        policy=ForegroundPolicy(app,bars,docks,island)
        close.callback(policy.timer.stop)
        tray=QSystemTrayIcon(app.style().standardIcon(QStyle.StandardPixmap.SP_ComputerIcon),app)
        menu=QMenu()
        menu.addAction('Encerrar Dysland PC',app.quit)
        tray.setToolTip('Dysland PC')
        tray.setContextMenu(menu)
        tray.show()
        if '--hide-taskbar' in sys.argv:
            subprocess.Popen([sys.executable,'-B',str(ROOT/'TaskbarGuard.pyw'),'--watch',str(os.getpid())],
                         cwd=str(ROOT),creationflags=subprocess.CREATE_NO_WINDOW,
                         stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        print(f'DYSLAND_PC_RUNNING docks={len(docks.items)} bars={len(bars.entries)} eq={state.equalizer.available}',flush=True)
        return app.exec()

if __name__=='__main__':
    probe='--check' in sys.argv[1:]
    if probe:
        sys.exit(main(True))
    DATA.mkdir(parents=True,exist_ok=True)
    log=DATA/'desktop.log'
    if log.exists() and log.stat().st_size>131072:
        log.replace(DATA/'desktop-anterior.log')
    with log.open('a',encoding='utf-8',buffering=1) as file, redirect_stderr(file), redirect_stdout(file):
        try:
            sys.exit(main())
        except Exception:
            traceback.print_exc()
            sys.exit(2)
