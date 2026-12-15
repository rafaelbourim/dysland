"""DWM group hover. Never grabs an image, writes pixels or samples other desktops."""
from dataclasses import dataclass
import ctypes as c
from os import getpid
from ctypes import wintypes as w

from PySide6.QtCore import QRect, QPoint, QTimer, Qt
from PySide6.QtWidgets import QLabel, QPushButton, QWidget
from native_preview import H, Properties, is_same_window, query, register, unregister, update
from adapter import minimized, visible

@dataclass(frozen=True)
class Tile:
    x:int
    y:int
    width:int
    height:int

def tile_layout(safe,anchor,count):
    if count<=0 or safe.width()<96 or safe.height()<105:
        return None,()
    count=min(count,4)
    gap=7
    cols=min(count,4,max(1,(safe.width()-gap)//(105+gap)))
    rows=(count+cols-1)//cols
    width=min(190,(safe.width()-(cols+1)*gap)//cols)
    height=min(110,(safe.height()-(rows+1)*gap)//rows)
    full_w=cols*width+(cols+1)*gap
    full_h=rows*height+(rows+1)*gap
    x=max(safe.left(),min(safe.right()-full_w+1,anchor.x()-full_w//2))
    y=max(safe.top(),min(safe.bottom()-full_h+1,anchor.y()-full_h-6))
    return QRect(x,y,full_w,full_h),tuple(
        Tile(gap+(index%cols)*(width+gap),gap+(index//cols)*(height+gap),width,height)
        for index in range(count))

class DwmBackend:
    def attach(self,dest,hwnd,pid,tile,dpr,*,probe_hidden=False):
        if probe_hidden and pid!=getpid():return None
        if not is_same_window(hwnd,pid) or (not probe_hidden and (not visible(hwnd) or minimized(hwnd))):
            return None
        thumb=H()
        if register(dest,hwnd,c.byref(thumb))!=0 or not thumb:
            return None
        source=w.SIZE()
        ok=False
        try:
            if query(thumb,c.byref(source))!=0 or min(source.cx,source.cy)<1:
                return None
            scale=min((tile.width-4)/source.cx,(tile.height-4)/source.cy)
            width=max(1,round(source.cx*scale));height=max(1,round(source.cy*scale))
            x=tile.x+(tile.width-width)//2;y=tile.y+(tile.height-height)//2
            rect=w.RECT(*[round(n*dpr) for n in (x,y,x+width,y+height)])
            properties=Properties(0x1|0x4|0x8|0x10,rect,w.RECT(),255,True,True)
            if not is_same_window(hwnd,pid) or update(thumb,c.byref(properties))!=0:
                return None
            ok=True
            return thumb
        finally:
            if not ok:unregister(thumb)

    def detach(self,thumb):
        return unregister(thumb)==0
    def source_visible(self,hwnd,pid):
        return is_same_window(hwnd,pid) and bool(visible(hwnd)) and not minimized(hwnd)

class GroupPreview(QWidget):
    def __init__(self,backend=None,*,card_action=None):
        super().__init__(None,Qt.WindowType.Tool|Qt.WindowType.FramelessWindowHint|
          Qt.WindowType.WindowStaysOnTopHint|Qt.WindowType.WindowDoesNotAcceptFocus|
          (Qt.WindowType.WindowTransparentForInput if card_action is None else Qt.WindowType.Widget))
        self.setWindowTitle("Dysland | Miniaturas do grupo")
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating)
        self.setStyleSheet("background:#18212a;border:1px solid #527083")
        self.backend=backend or DwmBackend()
        self.cells=[]
        self.buttons=[]
        self.card_action=card_action
        self.identity=''
        self.pages=()
        self.page=0
        self.page_generation=0
        self.selection=None
        self.focus_buttons=[]
        self.hover_exit=QTimer(self,interval=300,singleShot=True)
        self.hover_exit.timeout.connect(self.dismiss)
        self.timer=QTimer(self,interval=250)
        self.timer.timeout.connect(self.check)

    def schedule_leave(self):
        if self.card_action is None:self.dismiss()
        elif not self.underMouse():self.hover_exit.start()

    def enterEvent(self,event):
        self.hover_exit.stop()
        super().enterEvent(event)

    def leaveEvent(self,event):
        if self.card_action is not None:self.hover_exit.start()
        else:self.dismiss()
        super().leaveEvent(event)

    def perform(self,member,action,generation):
        if self.card_action and self.identity and generation==self.page_generation:
            ok=self.card_action(self.identity,member,action)
            self.dismiss()
            return ok
        return False
    def dismiss(self):
        self.identity=''
        self.pages=()
        self.page=0
        self.clear_page()
        self.hide()

    def clear_page(self):
        self.page_generation+=1
        self.timer.stop()
        self.hover_exit.stop()
        for button in self.buttons:
            button.hide();button.setParent(None);button.deleteLater()
        self.buttons.clear()
        for hwnd,pid,thumb,cover in self.cells:
            if thumb:self.backend.detach(thumb)
            cover.hide();cover.deleteLater()
        self.cells.clear()
        self.focus_buttons.clear()
        self.selection=None

    def open_group(self,members,point,screen,*,identity=""):
        self.dismiss()
        if screen is None:
            return False
        valid=[]
        actionable=bool(self.card_action and identity)
        for item in (members if actionable else members[:4]):
            if not isinstance(item,str):continue
            try:hwnd,pid=(int(x) for x in item.split(":"))
            except (TypeError,ValueError):continue
            if hwnd>0 and pid>0 and (hwnd,pid) not in valid:valid.append((hwnd,pid))
        safe=screen.availableGeometry()
        nav=31 if len(valid)>4 else 0
        body=safe.adjusted(0,0,0,-nav)
        bounds,tiles=tile_layout(body,point,len(valid))
        if not tiles:return False
        capacity=len(tiles)
        self.pages=tuple(tuple(valid[i:i+capacity]) for i in range(0,len(valid),capacity))
        self.identity=identity
        self.winId();self.windowHandle().setScreen(screen)
        self.setGeometry(bounds.adjusted(0,0,0,nav))
        self.page_tiles=tiles
        self.page_dpr=screen.devicePixelRatio()
        self.page_footer=bounds.height()
        return self.show_page(0)

    def select(self,index):
        self.selection=index
        for i,button in enumerate(self.focus_buttons):
            marked=i==index
            button.setProperty('cardSelected',marked)
            button.setStyleSheet('color:#e7f9ff;background:#235771;border:2px solid #a0e9ff;border-radius:4px' if marked else '')

    def keyboard(self,identity,command):
        if not self.isVisible() or not self.identity or identity!=self.identity or not self.cells:
            return False
        if command=='select':
            if self.selection is None:self.select(0)
            return True
        if command=='activate':
            if self.selection is None:return False
            hwnd,pid,*_=self.cells[self.selection]
            self.perform(f"{hwnd}:{pid}","focus",self.page_generation)
            # Consume Enter even when the fresh lookup refused a stale card.
            return True
        step={'left':-1,'right':1}.get(command)
        if step is None:return False
        index=self.selection
        if index is None:
            self.select(0 if step>0 else len(self.cells)-1)
            return True
        target=index+step
        if 0<=target<len(self.cells):
            self.select(target)
        elif self.show_page(self.page+step,self.page_generation):
            self.select(0 if step>0 else len(self.cells)-1)
        return True

    def navigate(self,identity,command):
        if not self.isVisible() or not self.identity or identity!=self.identity:
            return False
        if command=='dismiss':
            self.dismiss()
            return True
        offset={'previous':-1,'next':1}.get(command)
        if offset is None:return False
        keyboard_selected=self.selection is not None
        if not self.show_page(self.page+offset,self.page_generation):return False
        if keyboard_selected:self.select(0)
        return True

    def show_page(self,number,generation=None):
        if generation is not None and generation!=self.page_generation:return False
        if not 0<=number<len(self.pages):return False
        self.clear_page()
        self.page=number
        generation=self.page_generation
        valid=self.pages[number]
        for index,((hwnd,pid),tile) in enumerate(zip(valid,self.page_tiles),number*len(self.page_tiles)+1):
            if self.card_action is not None and self.identity:
                strip=26
                member=f"{hwnd}:{pid}"
                footer=tile.y+tile.height-strip
                for name,title,label,x,width in (
                    ("focus","Ativar",f"Ativar janela {index}",tile.x,tile.width-30),
                    ("close","×",f"Fechar janela {index}",tile.x+tile.width-27,27)):
                    button=QPushButton(title,self)
                    button.setObjectName(f"dock-card-{name}-{member}")
                    button.setAccessibleName(label)
                    button.setToolTip(label)
                    button.setGeometry(x,footer,width,strip)
                    button.clicked.connect(lambda checked=False,m=member,n=name,g=generation:self.perform(m,n,g))
                    self.buttons.append(button)
                    if name=="focus":self.focus_buttons.append(button)
                tile=Tile(tile.x,tile.y,tile.width,tile.height-strip-4)
            cover=QLabel(f"Janela {index}\nPrévia indisponível",self)
            cover.setStyleSheet("background:#243241;color:#d7e2f4;border:1px solid #43617b;border-radius:8px")
            cover.setAlignment(Qt.AlignmentFlag.AlignCenter)
            cover.setGeometry(tile.x,tile.y,tile.width,tile.height)
            thumb=self.backend.attach(int(self.winId()),hwnd,pid,tile,self.page_dpr)
            cover.setVisible(not thumb)
            self.cells.append((hwnd,pid,thumb,cover))
            if self.card_action is not None and self.identity:
                surface=QPushButton(self)
                surface.setObjectName(f"dock-card-surface-{member}")
                surface.setAccessibleName(f"Ativar janela {index}")
                surface.setGeometry(cover.geometry())
                surface.setStyleSheet("QPushButton{background:transparent;border:0px} QPushButton:hover{border:1px solid #8cb9d5}")
                surface.clicked.connect(lambda checked=False,m=member,g=generation:self.perform(m,"focus",g))
                self.buttons.append(surface)
        if len(self.pages)>1:
            y=self.page_footer
            counter=QLabel(f"{number+1} / {len(self.pages)}",self)
            counter.setObjectName("dock-page-count")
            counter.setAccessibleName(f"Pagina {number+1} de {len(self.pages)}")
            counter.setAlignment(Qt.AlignmentFlag.AlignCenter)
            counter.setStyleSheet("color:#d7e2f4;border:0")
            counter.setGeometry(37,y,self.width()-74,26)
            counter.show();self.buttons.append(counter)
            for step,glyph,name,x in ((-1,"\u2039","Anterior",7),(1,"\u203a","Próxima",self.width()-35)):
                control=QPushButton(glyph,self)
                control.setObjectName("dock-prev-page" if step<0 else "dock-next-page")
                control.setAccessibleName(f"Página {name.lower()}")
                control.setToolTip(f"Página {name.lower()}")
                control.setGeometry(x,y,28,26)
                control.setEnabled(0<=number+step<len(self.pages))
                control.clicked.connect(lambda _checked=False,n=number+step,g=generation:self.show_page(n,g))
                control.show();self.buttons.append(control)
        for widget in self.buttons:
            if not widget.isVisible():widget.show()
        self.show();self.timer.start()
        return True

    def check(self):
        for index,(hwnd,pid,thumb,cover) in enumerate(self.cells):
            if thumb and not self.backend.source_visible(hwnd,pid):
                self.backend.detach(thumb);cover.show()
                self.cells[index]=(hwnd,pid,None,cover)

    def closeEvent(self,event):
        self.dismiss();super().closeEvent(event)
