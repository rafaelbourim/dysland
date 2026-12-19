"""Candidate using the original Luma Dock assets with a Windows task adapter."""
import argparse
import ctypes as c
from hashlib import blake2s
from ctypes import wintypes as w
import os
from pathlib import Path
import subprocess
import sys

from PySide6.QtCore import QBuffer, QPoint, QFileInfo, QIODevice, QObject, Property, QStandardPaths, QTimer, QUrl, Signal, Slot, Qt
from PySide6.QtGui import QColor, QDesktopServices, QImage, QPixmap
from PySide6.QtQuick import QQuickView
from PySide6.QtWidgets import QApplication, QFileIconProvider, QWidget

ROOT=Path(__file__).resolve().parent
from adapter import activate, active, bind, snapshot
from pins import Pins, valid_path
from vitrine_pin import shortcut_icon
from activation_group import grouped_rows,current_target,identity_key
from app_identity import native_app_id
from desktop_actions import entries as desktop_entries, desktop_item, shell_action, show_folder, SETTINGS

kernel=c.WinDLL('kernel32',use_last_error=True)
open_process=bind(kernel,'OpenProcess',w.HANDLE,w.DWORD,w.BOOL,w.DWORD)
image_name=bind(kernel,'QueryFullProcessImageNameW',w.BOOL,w.HANDLE,w.DWORD,w.LPWSTR,c.POINTER(w.DWORD))
drive_type=bind(kernel,"GetDriveTypeW",w.UINT,w.LPCWSTR)
close=bind(kernel,'CloseHandle',w.BOOL,w.HANDLE)

def executable(pid):
    handle=open_process(0x1000,False,pid)
    if not handle:
        return ''
    try:
        name=c.create_unicode_buffer(32768)
        capacity=w.DWORD(len(name))
        if image_name(handle,0,name,c.byref(capacity)):
            return name.value
        return ''
    finally:
        close(handle)

# Window icons are borrowed handles; never destroy them. A bounded message avoids hung apps.
user=c.WinDLL('user32',use_last_error=True)
send_icon=bind(user,'SendMessageTimeoutW',c.c_ssize_t,w.HWND,w.UINT,w.WPARAM,w.LPARAM,w.UINT,w.UINT,c.POINTER(c.c_size_t))
class_icon=bind(user,'GetClassLongPtrW',c.c_size_t,w.HWND,c.c_int)
owner_pid=bind(user,'GetWindowThreadProcessId',w.DWORD,w.HWND,c.POINTER(w.DWORD))

def native_window_icon(hwnd,pid):
    p=w.DWORD()
    if not owner_pid(hwnd,c.byref(p)) or p.value!=pid:
        return ''
    handles=[]
    for kind in (1,2,0):
        out=c.c_size_t()
        if send_icon(hwnd,0x007f,kind,96,0x0002,25,c.byref(out)) and out.value:
            handles.append(out.value)
            break
    handles.extend((class_icon(hwnd,-14),class_icon(hwnd,-34)))
    for handle in handles:
        if handle:
            try:
                image=QImage.fromHICON(handle)
                if not image.isNull():
                    result=encode(QPixmap.fromImage(image))
                    if result:
                        return result
            except (TypeError,ValueError,OverflowError):
                continue
    return ''

def encode(pixmap):
    payload=QBuffer()
    if pixmap.isNull() or not payload.open(QIODevice.OpenModeFlag.WriteOnly):
        return ''
    return ('data:image/png;base64,'+bytes(payload.data().toBase64()).decode('ascii')
            if pixmap.save(payload,'PNG') else '')

# Send the documented Ctrl+Esc shortcut without unhiding Explorer's taskbar.
class _StartKey(c.Structure):
    _fields_=[('vk',w.WORD),('scan',w.WORD),('flags',w.DWORD),('time',w.DWORD),('extra',c.c_size_t)]
class _InputMouse(c.Structure):
    _fields_=[('x',w.LONG),('y',w.LONG),('data',w.DWORD),('flags',w.DWORD),('time',w.DWORD),('extra',c.c_size_t)]
class _InputPayload(c.Union):
    _fields_=[('keyboard',_StartKey),('mouse',_InputMouse)]
class _StartInput(c.Structure):
    _fields_=[('type',w.DWORD),('payload',_InputPayload)]

_key_state=bind(user,'GetAsyncKeyState',c.c_short,c.c_int)
_send_input=bind(user,'SendInput',w.UINT,w.UINT,c.POINTER(_StartInput),c.c_int)

def open_start_menu():
    ctrl,esc,up=0xA2,0x1B,2
    if any(_key_state(vk)&0x8000 for vk in (0x10,0x11,0x12,0x5B,0x5C,esc)):
        return False
    def event(vk,flags):
        return _StartInput(1,_InputPayload(keyboard=_StartKey(vk,0,flags,0,0)))
    events=(_StartInput*4)(event(ctrl,0),event(esc,0),event(esc,up),event(ctrl,up))
    sent=_send_input(4,events,c.sizeof(_StartInput))
    if 0<sent<4:
        releases=[event(ctrl,up)] if sent!=2 else [event(esc,up),event(ctrl,up)]
        _send_input(len(releases),(_StartInput*len(releases))(*releases),c.sizeof(_StartInput))
    return sent==4

class Dock(QObject):
    changed=Signal()
    searchRequested=Signal()
    preview_requested=Signal(str,int,int)
    preview_dismissed=Signal()
    preview_leave=Signal()
    preview_navigation=Signal(str,str)
    group_preview_requested=Signal(list,int,int)

    def __init__(self,parent=None,pins=None,vitrine_pin=None,*,fixture=False,window_action=None):
        super().__init__(parent)
        self.icons=QFileIconProvider()
        self.pins=pins
        self.vitrine_pin=vitrine_pin
        self.vitrine_icon=encode(shortcut_icon()) if vitrine_pin and vitrine_pin.app else ''
        self.fixture=fixture
        self.window_action=window_action
        self.card_keys=None
        self.live_windows={}
        self.path_by_id={}
        self.member_order={}
        self.group_members={}
        self.next_order=0
        self.cache={}
        self.window_icons={}
        self.rows=[]
        self.timer=QTimer(self,interval=850)
        self.timer.timeout.connect(self.refresh)
        self.refresh()
        self.timer.start()

    @Property('QVariantList',notify=changed)
    def windows(self):
        return self.rows

    def icon(self,path):
        if path in self.cache:
            return self.cache[path]
        drive, _ = os.path.splitdrive(path)
        local=len(drive)==2 and drive[1]==':'
        icon=(self.icons.icon(QFileInfo(path)) if local
              else self.icons.icon(QFileIconProvider.IconType.File))
        value=encode(icon.pixmap(72,72))
        if not value and local:
            value=self.icon('')
        if len(self.cache)>=160:
            self.cache.clear()
        self.cache[path]=value or QUrl.fromLocalFile(str(ROOT/'assets'/'app-fallback.svg')).toString()
        return self.cache[path]

    def refresh(self):
        running=[]
        paths={}
        opened=set()
        app_ids={}
        foreground=0 if self.fixture else int(active() or 0)
        for row in ([] if self.fixture else snapshot()):
            hwnd,pid=map(int,row['id'].split(':'))
            path=os.path.normcase(executable(pid))
            app_id=native_app_id(hwnd,pid)
            app_ids[row['id']]=app_id
            pinnable=identity_key(path,app_id)==('exe',path) and valid_path(path)
            if pinnable:
                opened.add(path)
                paths[row['id']]=path
            cache_key=(row['id'],path,app_id)
            if cache_key not in self.window_icons:
                self.window_icons[cache_key]=native_window_icon(hwnd,pid) or self.icon(path)
            running.append(dict(row,icon=self.window_icons[cache_key],running=True,active=hwnd==foreground,
                                pinnable=bool(self.pins and pinnable),pinned=bool(self.pins and pinnable and self.pins.find(path))))
        self.live_windows={r['id']:r for r in running}
        present=set(self.live_windows)
        self.window_icons={k:v for k,v in self.window_icons.items() if k[0] in present}
        self.member_order={k:v for k,v in self.member_order.items() if k in present}
        for r in running:
            if r['id'] not in self.member_order:
                self.member_order[r['id']]=self.next_order
                self.next_order+=1
        running,self.group_members=grouped_rows(running,paths,self.member_order,app_ids)
        def pinned(key,title,name):
            return dict(id=key,title=title,icon=QUrl.fromLocalFile(str(ROOT/'assets'/name)).toString(),
                        running=False,active=False,pinnable=False,pinned=False)
        kept=[]
        for saved in self.pins.items if self.pins else []:
            path=saved['path']
            if path in opened:
                continue
            ident='pin:'+blake2s(path.encode(),digest_size=12).hexdigest()
            paths[ident]=path
            kept.append(dict(id=ident,title=saved['title'],icon=self.icon(path),
                             running=False,active=False,pinnable=True,pinned=True))
        self.path_by_id=paths
        rows=[pinned('start','Menu Iniciar','windows-start.svg'),pinned('files','Explorador','explorer-luma.svg'),pinned('apps','Aplicativos','apps-original.svg'),pinned('search','Buscar no Luma','search-original.svg')]
        if self.vitrine_pin and self.vitrine_pin.enabled and self.vitrine_pin.app:
            rows.append(dict(id='app:vitrine-local-whatsapp',title='Vitrine Local - WhatsApp',
                icon=self.vitrine_icon or self.icon(self.vitrine_pin.app.shortcut),running=False,active=False,pinnable=True,pinned=True))
        rows+=kept+running+[pinned('downloads','Downloads','downloads-original.svg')]
        if self.rows!=rows:
            self.rows=rows
            self.changed.emit()

    @Slot(str)
    def togglePin(self,identity):
        if identity=='app:vitrine-local-whatsapp':
            if self.vitrine_pin and self.vitrine_pin.set_enabled(False):self.refresh()
            return
        path=self.path_by_id.get(identity)
        row=next((r for r in self.rows if r['id']==identity and r['pinnable']),None)
        if self.pins and path and row and self.pins.toggle(path,Path(path).stem):
            self.refresh()

    @Slot(result="QVariantList")
    def desktopRows(self):
        return desktop_entries()

    @Slot(str,str,result=bool)
    def desktopAction(self, action, name=""):
        if self.fixture:
            return False
        if action=="folder":
            return show_folder()
        if action in SETTINGS:
            return shell_action(SETTINGS[action])
        path=desktop_item(name)
        if path is None:
            return False
        if action=="reveal":
            return show_folder(path)
        if action=="copy":
            QApplication.clipboard().setText(str(path))
            return True
        if action=="open":
            return shell_action(path)
        if action=="properties":
            return shell_action(path,"properties")
        return False

    def app_menu_path(self, identity):
        ids=self.menu_members(identity) or (identity,)
        paths={self.path_by_id.get(key,'') for key in ids}
        paths.discard('')
        if len(paths)!=1:
            return None
        raw=next(iter(paths))
        return Path(raw) if (valid_path(raw) and
                             drive_type(os.path.splitdrive(raw)[0]+'\\')==3 and
                             Path(raw).is_file()) else None

    @Slot(str,result=bool)
    def hasAppActions(self, identity):
        return self.app_menu_path(identity) is not None

    @Slot(str,str,result=bool)
    def appMenuAction(self,identity,action):
        if self.fixture:
            return False
        self.refresh()
        path=self.app_menu_path(identity)
        if path is None:
            return False
        if action=="properties":
            return shell_action(path,"properties")
        if action=="reveal":
            return show_folder(path)
        if action=="copy":
            QApplication.clipboard().setText(str(path))
            return True
        if action=="new":
            return shell_action(path)
        return False

    def menu_members(self,identity):
        group=self.group_members.get(identity)
        if group:return group[0]
        return (identity,) if identity in self.live_windows else ()

    @Slot(str,result="QVariantList")
    def contextRows(self,identity):
        self.refresh()
        if self.window_action is None:return []
        return [{"id":key,"title":" ".join(self.live_windows[key]["title"].split())[:80]}
                for key in self.menu_members(identity)[:16] if key in self.live_windows]

    @Slot(str,str,str,result=bool)
    def contextWindowAction(self,identity,member,action):
        if self.window_action is None or action not in ("focus","close"):
            return False
        self.refresh()
        if member not in self.menu_members(identity) or member not in self.live_windows:
            return False
        return bool(self.window_action(member,action))

    @Slot(str,str,result=bool)
    def keyboardCard(self,identity,command):
        if self.card_keys is None or command not in ('select','left','right','activate'):
            return False
        if not any(r['id']==identity and r['running'] for r in self.rows):
            return False
        return bool(self.card_keys(identity,command))

    @Slot(str,str,result=bool)
    def navigatePreview(self,identity,command):
        if self.window_action is None or command not in ('previous','next','dismiss'):
            return False
        if not any(r['id']==identity and r['running'] for r in self.rows):
            return False
        self.preview_navigation.emit(identity,command)
        return True

    @Slot(str,int,int)
    def previewWindow(self,identity,x,y):
        if any(row['running'] and row['id']==identity for row in self.rows):
            group=self.group_members.get(identity)
            if group:self.group_preview_requested.emit(list(group[0]),x,y)
            else:self.preview_requested.emit(identity,x,y)

    @Slot()
    def leavePreview(self):
        self.preview_leave.emit()

    @Slot()
    def closePreview(self):
        self.preview_dismissed.emit()

    @Slot(str,result=bool)
    def openWindow(self,identity):
        if identity=='app:vitrine-local-whatsapp':
            return bool(self.vitrine_pin and self.vitrine_pin.activate())
        if identity.startswith('group:') and not self.fixture:
            # The member list is resolved again at click time, like the original.
            self.refresh()
            group=self.group_members.get(identity)
            if not group:
                return False
            foreground=int(active() or 0)
            current=next((item for item in group[0] if int(item.split(':')[0])==foreground),None)
            target=current_target(*group,current)
            return bool(target and activate(target,minimize_active=False))
        if self.fixture:
            return False
        if identity=='start':
            return open_start_menu()
        if identity=='search':
            self.searchRequested.emit()
            return True
        if identity=='files':
            return QDesktopServices.openUrl(QUrl.fromLocalFile(QStandardPaths.writableLocation(QStandardPaths.HomeLocation)))
        if identity=='downloads':
            return QDesktopServices.openUrl(QUrl.fromLocalFile(QStandardPaths.writableLocation(QStandardPaths.DownloadLocation)))
        if identity=='apps':
            root=os.environ.get('WINDIR')
            if not root:
                return False
            explorer=Path(root)/'explorer.exe'
            try:
                subprocess.Popen([str(explorer),'shell:AppsFolder'],creationflags=subprocess.CREATE_NO_WINDOW)
                return True
            except OSError:
                return False
        if identity.startswith('pin:'):
            path=self.path_by_id.get(identity,'')
            if (not self.pins or not self.pins.find(path) or not valid_path(path) or
                    drive_type(os.path.splitdrive(path)[0]+'\\')!=3 or not Path(path).is_file()):
                return False
            try:
                subprocess.Popen([path],cwd=str(Path(path).parent),close_fds=True)
                return True
            except OSError:
                return False
        return any(row['running'] and row['id']==identity for row in self.rows) and activate(identity)

def main():
    p=argparse.ArgumentParser()
    p.add_argument('--smoke',action='store_true')
    args=p.parse_args()
    app=QApplication([])
    from native_preview import Preview
    from native_group_preview import GroupPreview
    bridge=Dock(app)
    view=QQuickView()
    view.setTitle('Luma Dock - teste do port')
    view.setColor(QColor('transparent'))
    view.setFlags(Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint)
    view.setResizeMode(QQuickView.ResizeMode.SizeRootObjectToView)
    view.rootContext().setContextProperty('dockBridge',bridge)
    view.setSource(QUrl.fromLocalFile(str(ROOT/'Dock.qml')))
    if view.status()!=QQuickView.Status.Ready:
        return 1
    view.resize(min(1000,len(bridge.windows)*48+120),90)
    view.show()
    preview=Preview()
    group_preview=GroupPreview()
    def show_preview(identity,x,y):
        group_preview.dismiss()
        hwnd,pid=map(int,identity.split(':'))
        preview.open_preview(hwnd,pid,view.mapToGlobal(QPoint(x,y)),view.screen())
    bridge.preview_requested.connect(show_preview)
    bridge.preview_dismissed.connect(preview.dismiss)
    bridge.preview_dismissed.connect(group_preview.dismiss)
    def show_group(ids,x,y):
        preview.dismiss()
        group_preview.open_group(ids,view.mapToGlobal(QPoint(x,y)),view.screen())
    bridge.group_preview_requested.connect(show_group)
    if args.smoke:
        def check():
            rows=bridge.windows
            icons=[r for r in rows if r['running'] and r['icon'].startswith('data:image/png;base64,')]
            ready=view.isVisible() and len(icons)>0 and len(rows)==len(icons)+3
            if ready:
                frame=view.grabWindow()
                ready=not frame.isNull()
                if ready:
                    frame.save(str(ROOT/'Dock-candidato.png'))
            # Use a synthetic owned window to verify DWM registration, sizing and cleanup.
            import os
            sample=QWidget()
            sample.setWindowTitle('Luma DWM test')
            sample.resize(260,150)
            sample.show()
            app.processEvents()
            dwm_ok=preview.open_preview(int(sample.winId()),os.getpid(),view.mapToGlobal(QPoint(80,0)),view.screen())
            dwm_ok=dwm_ok and preview.isVisible() and preview.thumb is not None
            preview.dismiss()
            dwm_ok=dwm_ok and preview.thumb is None and not preview.isVisible()
            sample.close()
            print(f'DOCK_NATIVE_PREVIEW_OK={dwm_ok}',flush=True)
            ready=ready and dwm_ok
            print(f'DOCK_ORIGINAL_READY={ready} REAL_WINDOW_ICONS={len(icons)} ORIGINAL_PINNED=3',flush=True)
            app.exit(0 if ready else 2)
        QTimer.singleShot(1300,check)
    try:
        return app.exec()
    finally:
        preview.close()
        group_preview.close()
        bridge.timer.stop()
        view.setSource(QUrl())

if __name__=='__main__':
    sys.exit(main())
