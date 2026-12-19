
import os, sys
from pathlib import Path
p=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else Path(__file__).resolve().parents[1]
os.chdir(p/'app')
sys.path.insert(0,str(p/'app'))
os.environ.update(QT_QPA_PLATFORM='offscreen:configfile=monitor-fixture.json',QT_QUICK_BACKEND='software')
from PySide6.QtWidgets import QApplication
from PySide6.QtTest import QTest
from integracao import Docks, Dock
from types import SimpleNamespace
app=QApplication([])
from rbglass import register_glass
register_glass()
def factory(v):
 b=Dock(v,fixture=True);b.timer.stop();return b
d=Docks(app,SimpleNamespace(show=lambda *a:None),persist=False,dock_factory=factory,preview_only=True)
v=d.items[0][0];q=v.rootObject()
d.apply_visibility(v,False)
QTest.qWait(80)
assert 0 < q.property('shelfReveal') < 1 and not q.property('dockInteractive')
d.apply_visibility(v,True)
QTest.qWait(355)
assert v.isVisible() and q.property('shelfReveal')==1
d.apply_visibility(v,False)
QTest.qWait(290)
assert not v.isVisible() and q.property('shelfReveal')==0
d.reduced_motion=True
d.apply_visibility(v,True)
assert v.isVisible() and q.property('shelfReveal')==1
d.apply_visibility(v,False)
assert not v.isVisible()
d.close()
print('DOCK_MOTION_OK reversal=1 settle=1 reduce=1')
