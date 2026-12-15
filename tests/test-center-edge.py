import os,sys
from pathlib import Path
from types import SimpleNamespace
d=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else Path(__file__).resolve().parents[1];os.chdir(d/'app')
sys.path.insert(0,str(d/'app'))
os.environ.update(QT_QPA_PLATFORM='offscreen:configfile=monitor-fixture.json',QT_QUICK_BACKEND='software')
from PySide6.QtWidgets import QApplication
from PySide6.QtCore import QMetaObject,QObject
from PySide6.QtTest import QTest
from integracao import Docks,Dock
from island.host import IslandHost,IslandState
app=QApplication([])
s=IslandState(fixture=True,media=True,media_fixture=True)
s.media._receive({**s.media.snapshot,'canPlayPause':True,'canPrevious':True,'canNext':True},'fixture_a')
h=IslandHost(app,state=s,top_offset=28)
q=h.root; QTest.qWait(340)
eyes=q.findChild(QObject,'islandEyes')
surface=q.findChild(QObject,'islandSurface')
assert abs(eyes.x()+eyes.width()/2-surface.width()/2)<1
changes=[]
h.view.widthChanged.connect(lambda *_:changes.append(h.view.width()))
assert QMetaObject.invokeMethod(q,'showMedia')
for _ in range(38): QTest.qWait(17)
assert q.property('islandExpanded') and len(changes)<=3,changes
def factory(view):
 dock=Dock(view,fixture=True);dock.timer.stop();return dock
docks=Docks(app,SimpleNamespace(show=lambda *_:None),persist=False,dock_factory=factory,preview_only=True)
view,*_=docks.items[0]
base=docks.rest_geometry(view)
bottom=docks.items[0][3].geometry().bottom()+1
docks.apply_visibility(view,False); QTest.qWait(115)
assert base.y()<view.y()<bottom
assert view.y()+view.height()>bottom
QTest.qWait(210)
assert not view.isVisible() and view.y()>=bottom,(view.y(),bottom)
docks.apply_visibility(view,True);QTest.qWait(410)
assert view.isVisible() and view.geometry()==base
docks.close();h.view.close()
print('CENTER_AND_EDGE_OK centered=1 island_native_width_updates=%d dock_crosses_physical_edge=1 no_spill_mask=1'%len(changes),flush=True)
