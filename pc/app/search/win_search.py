"""Read-only Windows app catalog for the integrated Luma search."""
import json
import os
from pathlib import Path
import re
import subprocess
import time
import unicodedata

from PySide6.QtCore import QObject,Property,QMetaObject,QProcess,QTimer,QUrl,Signal,Slot,Qt
from PySide6.QtGui import QColor
from PySide6.QtQuick import QQuickView

HERE=Path(__file__).resolve().parent
APP_ID=re.compile(r'[\w.!{}-]{1,260}\Z',re.ASCII)
SCRIPT="[Console]::OutputEncoding=[Text.Encoding]::UTF8; $ErrorActionPreference='Stop'; @(Get-StartApps | Select-Object -First 1000 Name,AppID) | ConvertTo-Json -Compress"

def textkey(value):
    return ''.join(c for c in unicodedata.normalize('NFKD',value.casefold()) if not unicodedata.combining(c)).strip()

def catalog(data):
    if len(data)>450_000:
        return None
    values=json.loads(data.decode('utf-8-sig'))
    if isinstance(values,dict):
        values=[values]
    items={}
    for row in values if isinstance(values,list) else ():
        if not isinstance(row,dict):
            continue
        name,ident=row.get('Name'),row.get('AppID')
        if isinstance(name,str) and isinstance(ident,str) and APP_ID.fullmatch(ident):
            title=' '.join(''.join(c for c in name[:256] if c.isprintable()).split())
            if title:
                items.setdefault(ident,{'id':ident,'title':title})
    return list(items.values())

def open_start_app(ident):
    if not APP_ID.fullmatch(ident):
        return False
    explorer=Path(os.environ.get('WINDIR',r'C:\Windows'))/'explorer.exe'
    try:
        subprocess.Popen([str(explorer),'shell:AppsFolder\\'+ident],creationflags=subprocess.CREATE_NO_WINDOW)
        return True
    except OSError:
        return False

class Finder(QObject):
    changed=Signal()
    chosen=Signal()

    def __init__(self,reduced,opener=open_start_app,parent=None):
        super().__init__(parent)
        self.reduced_value=reduced
        self._apps=[]
        self._rows=[]
        self._query=''
        self._status='Buscando aplicativos…'
        self._ttl=0
        self._loading=False
        self.opener=opener
        self.proc=QProcess(self)
        self.proc.setStandardErrorFile(QProcess.nullDevice())
        self.proc.finished.connect(self._finish)
        self.proc.errorOccurred.connect(self._error)
        self.deadline=QTimer(self,interval=6500,singleShot=True)
        self.deadline.timeout.connect(self._abort)

    @Property(bool,constant=True)
    def reduced(self):
        return self.reduced_value

    @Property('QVariantList',notify=changed)
    def rows(self):
        return self._rows

    @Property(str,notify=changed)
    def status(self):
        return self._status

    def refresh(self):
        if self._loading or time.monotonic()<self._ttl:
            return
        self._loading=True
        self._status='Buscando aplicativos…'
        self.changed.emit()
        base=Path(os.environ.get('WINDIR',r'C:\Windows'))
        shell=base/'System32'/'WindowsPowerShell'/'v1.0'/'powershell.exe'
        self.proc.start(str(shell),['-NoProfile','-NonInteractive','-WindowStyle','Hidden','-Command',SCRIPT])
        self.deadline.start()

    def _finish(self,code,result):
        if not self._loading:
            return
        self.deadline.stop()
        try:
            items=catalog(bytes(self.proc.readAllStandardOutput())) if code==0 and result==QProcess.ExitStatus.NormalExit else None
        except (ValueError,UnicodeError):
            items=None
        self._ready(items)

    def _error(self,error):
        if self._loading and error==QProcess.ProcessError.FailedToStart:
            self.deadline.stop()
            self._ready(None)

    def _abort(self):
        if self.proc.state()!=QProcess.ProcessState.NotRunning:
            self.proc.kill()

    @Slot(object)
    def _ready(self,items):
        self._loading=False
        self._ttl=time.monotonic()+(90 if items is not None else 8)
        self._apps=items or []
        self.query(self._query)
        if items is None:
            self._status='Catálogo do Windows indisponível'
            self.changed.emit()

    @Slot(str)
    def query(self,text):
        self._query=textkey(text[:100])
        out=[]
        if self._query:
            tokens=self._query.split()
            for row in self._apps:
                name=textkey(row['title'])
                if all(t in name for t in tokens):
                    out.append((not name.startswith(self._query),len(name),name,row))
        self._rows=[x[3] for x in sorted(out,key=lambda x:x[:3])[:6]]
        self._status='Buscando aplicativos…' if self._loading else 'Nenhum aplicativo encontrado'
        self.changed.emit()

    @Slot(str)
    def openResult(self,ident):
        if any(r['id']==ident for r in self._rows) and self.opener(ident):
            self.dismiss()

    @Slot()
    def dismiss(self):
        self.chosen.emit()

class Search:
    def __init__(self,app,reduced,opener=open_start_app):
        self.screen=None
        self.view=QQuickView()
        self.view.setTitle('Dysland | Busca')
        self.view.setFlags(Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint | Qt.WindowType.WindowStaysOnTopHint)
        self.view.setResizeMode(QQuickView.ResizeMode.SizeRootObjectToView)
        self.view.setColor(QColor('transparent'))
        self.finder=Finder(reduced,opener,app)
        self.finder.chosen.connect(self.view.hide)
        self.view.rootContext().setContextProperty('finder',self.finder)
        self.view.setSource(QUrl.fromLocalFile(str(HERE/'Search.qml')))
        if self.view.status()!=QQuickView.Status.Ready:
            raise RuntimeError('Search UI did not load')
        self.root=self.view.rootObject()
        self.root.desiredHeightChanged.connect(self.place)

    def place(self):
        screen=self.screen
        if not screen:
            return
        work=screen.availableGeometry()
        width=min(600,work.width()-28)
        height=min(max(70,self.root.property('desiredHeight')),max(70,work.height()-105))
        self.view.setGeometry(work.x()+(work.width()-width)//2,work.y()+76,width,height)

    def show(self,screen):
        self.screen=screen
        self.view.setScreen(screen)
        self.place()
        self.finder.refresh()
        self.view.show()
        self.view.raise_()
        self.view.requestActivate()
        QTimer.singleShot(0,lambda:QMetaObject.invokeMethod(self.root,'reset') if self.view.isVisible() else None)

    def close(self):
        self.finder.deadline.stop()
        self.finder._abort()
        self.view.close()
        self.view.setSource(QUrl())
