"""Port of the Linux Artwork item; bounded WinRT album art, no file/URL loads."""
import base64
from PySide6.QtCore import Property,Signal,QRectF,QSize,QBuffer,QByteArray,QIODevice,Qt
from PySide6.QtGui import QImage,QPainter,QPainterPath,QImageReader
from PySide6.QtQuick import QQuickPaintedItem
from PySide6.QtQml import qmlRegisterType

class ArtworkItem(QQuickPaintedItem):
    sourceChanged=Signal()
    radiusChanged=Signal()
    def __init__(self,parent=None):
        super().__init__(parent)
        self._source=""; self._image=QImage(); self._radius=10.
        self.setAntialiasing(True)
    ready=Property(bool,lambda self:not self._image.isNull(),notify=sourceChanged)
    @Property(str,notify=sourceChanged)
    def source(self): return self._source
    @source.setter
    def source(self,value):
        if not isinstance(value,str): value=""
        if self._source==value: return
        self._source=value
        self._image=QImage()
        mime, sep, blob= value.partition(",")
        if sep and mime in ("data:image/jpeg;base64","data:image/png;base64","data:image/webp;base64") and len(blob)<=700000:
            try:
                raw=base64.b64decode(blob,validate=True)
                buffer=QBuffer()
                buffer.setData(QByteArray(raw)); buffer.open(QIODevice.OpenModeFlag.ReadOnly)
                reader=QImageReader(buffer)
                size=reader.size()
                if bytes(reader.format()) in (b"jpeg",b"png",b"webp") and size.isValid() and max(size.width(),size.height())<=4096:
                    reader.setScaledSize(size.scaled(QSize(448,448),Qt.AspectRatioMode.KeepAspectRatio) if max(size.width(),size.height())>448 else size)
                    self._image=reader.read()
            except (ValueError,TypeError): pass
        self.sourceChanged.emit()
        self.update()
    @Property(float,notify=radiusChanged)
    def radius(self):return self._radius
    @radius.setter
    def radius(self,value):
        value=max(0,min(128,value))
        if value!=self._radius:
            self._radius=value
            self.radiusChanged.emit();self.update()
    def paint(self,painter):
        if self._image.isNull(): return
        t=self.boundingRect()
        if t.isEmpty():return
        radius=min(self._radius,t.width()/2,t.height()/2)
        clip=QPainterPath();clip.addRoundedRect(t,radius,radius)
        image=self._image
        factor=max(t.width()/image.width(),t.height()/image.height())
        w,h=t.width()/factor,t.height()/factor
        painter.save()
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
        painter.setClipPath(clip)
        painter.drawImage(t,image,QRectF((image.width()-w)/2,(image.height()-h)/2,w,h))
        painter.restore()

_registered=False
def register():
    global _registered
    if not _registered:
        qmlRegisterType(ArtworkItem,"Luma.Media",1,0,"Artwork")
        _registered=True

