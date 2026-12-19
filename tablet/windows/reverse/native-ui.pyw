from pathlib import Path
import ctypes as C
from ctypes import wintypes as W
import sys, time

if __name__!="__main__":raise RuntimeError()
from PySide6.QtCore import QTimer, Qt
from PySide6.QtGui import QCursor, QActionGroup
from PySide6.QtWidgets import QApplication, QPushButton, QMenu
sys.path.insert(0,str(Path(__file__).resolve().parent))
import native_display as nd
id=int(sys.argv[1]); pid=int(sys.argv[2])
app=QApplication([])
app.setQuitOnLastWindowClosed(False)
badge=QPushButton("⚙")
badge.setObjectName("DyslandNativeDisplaySettings")
badge.setAccessibleName("Configurações da segunda tela")
badge.setToolTip("Configurações da segunda tela")
badge.setWindowTitle("Dysland - Ajustes do monitor")
badge.setFixedSize(34,34)
badge.setWindowFlags(Qt.Tool|Qt.FramelessWindowHint|Qt.WindowStaysOnTopHint|Qt.WindowDoesNotAcceptFocus)
badge.setAttribute(Qt.WA_ShowWithoutActivating)
badge.setStyleSheet("QPushButton{color:#e5ebf3;background:rgba(37,43,51,180);border:1px solid #bbc5d05a;border-radius:10px;font-size:20px} QPushButton:hover{background:#374251;color:white}")
menu=QMenu(badge)
menu.setTitle("Monitor do Galaxy")
head=menu.addAction("Monitor do Galaxy");head.setEnabled(False)
scale=menu.addMenu("Tamanho da interface")
orient=menu.addMenu("Orientação e resolução")
position=menu.addMenu("Posição em relação ao tablet")
group=QActionGroup(position);group.setExclusive(True)
mouse=menu.addMenu("Escala do mouse")
mouse_group=QActionGroup(mouse);mouse_group.setExclusive(True)
error=menu.addAction("");error.setEnabled(False);error.setVisible(False)
state={"closed":False,"seen":False,"started":time.monotonic()}

def apply(**arg):
    try:nd.configure(id,**arg);error.setVisible(False)
    except Exception as e:error.setText(str(e));error.setVisible(True);QTimer.singleShot(0,popup)

for label,v in (("Paisagem · 1080p","1080p"),("Paisagem · 720p","720p"),("Retrato · 1080p","retrato")):
    a=orient.addAction(label);a.triggered.connect(lambda checked=False,value=v:apply(mode=value))
for label,v in (("Menor",160),("Médio",200),("Maior",240)):
    a=scale.addAction(label);a.triggered.connect(lambda checked=False,value=v:apply(density=value))
for label,v in (("Esquerda","left"),("Direita","right"),("Em cima","top"),("Embaixo","bottom")):
    a=position.addAction(label)
    a.setCheckable(True);a.setData(v);group.addAction(a)
    a.triggered.connect(lambda checked=False,value=v:apply(side=value))
def sync_position():
    chosen=nd.read(nd.PREF,{}).get("side","left")
    for action in group.actions():action.setChecked(action.data()==chosen)
position.aboutToShow.connect(sync_position)
for label,v in (("Correspondência 1:1","native"),("Automática do Android","auto")):
    a=mouse.addAction(label);a.setCheckable(True);a.setData(v);mouse_group.addAction(a)
    a.triggered.connect(lambda checked=False,value=v:apply(projection=value))
def sync_mouse():
    chosen=nd.read(nd.PREF,{}).get("projection","native")
    for action in mouse_group.actions():action.setChecked(action.data()==chosen)
mouse.aboutToShow.connect(sync_mouse)
menu.addSeparator()
stop=menu.addAction("Desconectar segunda tela")
def end():
    try:nd.close_native()
    except Exception:return
    state["closed"]=True;app.quit()
stop.triggered.connect(end)
def popup():
    menu.popup(badge.mapToGlobal(badge.rect().bottomLeft()))
badge.clicked.connect(popup)
def tick():
    v=nd.windows_viewer()
    if not v or v[1]!=pid:
        badge.hide()
        if state["seen"] or time.monotonic()-state["started"]>11:
            try:nd.close_native(False,expected_pid=pid)
            except Exception:pass
            app.quit()
        return
    state["seen"]=True
    screen=app.primaryScreen().geometry()
    if badge.x()!=screen.x()+12 or badge.y()!=screen.y()+11:
        badge.move(screen.x()+12,screen.y()+11)
    active=nd.foreground() in (v[0],int(badge.winId()))
    if (active or menu.isVisible()) and nd.visible(v[0]) and not nd.iconic(v[0]):
        if not badge.isVisible():badge.show()
    elif badge.isVisible():badge.hide()
timer=QTimer();timer.timeout.connect(tick);timer.start(180)
tick();app.exec()
