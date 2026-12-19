"""Windows adapter for the original Luma LRCLIB lookup."""
from collections import OrderedDict
from threading import Thread
from time import monotonic
from PySide6.QtCore import QObject,Property,Slot,Signal
from .lyrics_catalog import signature, lookup, RateLimited

class LyricsBridge(QObject):
    changed=Signal()
    reply=Signal(object)
    viewOpen=Property(bool,lambda s:s._open,notify=changed)
    authorized=Property(bool,lambda s:s._allowed,notify=changed)
    snapshot=Property("QVariantMap",lambda s:dict(s._data),notify=changed)
    def __init__(self,parent,media,fixture=False):
        super().__init__(parent)
        self._media=media;self._fixture=fixture;self._open=False;self._allowed=False
        self._active=None;self._wanted=None;self._cache=OrderedDict()
        self._until=0;self._data={}
        media.changed.connect(self._sync)
        self.reply.connect(self._receive)
    def _show(self,value):
        if value!=self._data:
            self._data=value
            self.changed.emit()
    @Slot(bool)
    def setOpen(self,on):
        if self._open!=bool(on):
            self._open=bool(on)
            self.changed.emit()
        self._sync()
    @Slot()
    def allow(self):
        if not self._open:return
        self._allowed=True
        self.changed.emit()
        self._sync()
    @Slot()
    def close(self):
        self._open=False;self._allowed=False;self._wanted=None
        self._cache.clear()
    @Slot()
    def _sync(self):
        if not self._open:return
        if not self._allowed:
            self._show({"state":"consent","message":"A busca envia apenas título, artista, álbum e duração da faixa ao LRCLIB."})
            return
        q=signature(self._media.snapshot)
        if q is None:
            self._wanted=None
            self._show({"state":"missing","message":"Este player não informou título, artista ou duração suficientes."})
            return
        key=tuple(sorted(q.items()));self._wanted=key
        entry=self._cache.get(key)
        if entry and entry[0]>monotonic():
            self._cache.move_to_end(key)
            self._show(entry[1]);return
        if monotonic()<self._until:
            self._show({"state":"offline","message":"O catálogo pediu uma pausa. Tente mais tarde."})
            return
        self._show({"state":"loading","message":"Buscando letra…"})
        if self._active is not None:return
        self._active=key
        if self._fixture:
            self._receive((key,{"state":"synced","lines":[{"at":0,"text":"Verso de teste anterior"},{"at":40,"text":"Verso de teste atual"},{"at":58,"text":"Verso de teste seguinte"}]},300,0))
            return
        def work():
            wait=0;ttl=3600
            try:
                value=lookup(q)
            except RateLimited as error:
                wait=max(15,error.delay);ttl=wait
                value={"state":"offline","message":"O catálogo pediu uma pausa. Tente mais tarde."}
            except (OSError,ValueError,TypeError,RuntimeError):
                ttl=30
                value={"state":"offline","message":"Não deu para consultar o LRCLIB agora."}
            try:self.reply.emit((key,value,ttl,wait))
            except RuntimeError:pass
        Thread(target=work,name="luma-lrclib",daemon=True).start()
    @Slot(object)
    def _receive(self,payload):
        key,value,ttl,wait=payload
        self._active=None
        if wait:self._until=monotonic()+wait
        self._cache[key]=(monotonic()+ttl,value)
        self._cache.move_to_end(key)
        while len(self._cache)>24:self._cache.popitem(last=False)
        if self._open:self._sync()

