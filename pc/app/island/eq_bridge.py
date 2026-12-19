"""Windows candidate profile editor. It does not enable or route live audio."""
from pathlib import Path
from PySide6.QtCore import QObject, Property, Signal, Slot
from .audio_mixer import AudioOutput, WindowsMixer
from .eq_model import Profiles, PRESETS, builtin, validate
from .apo_config import publish

class Equalizer(QObject):
    changed=Signal()
    def __init__(self,parent,folder=None,fixture=False):
        super().__init__(parent)
        self._folder=folder
        self._fixture=fixture
        self._endpoint=''
        self._devices=[]
        self._rows=[]
        self._status=''
        self._preset='Original'
        self._cfg=builtin('Original')
        self._profiles=Profiles(Path(folder)/'eq.json') if folder else None

    available=Property(bool,lambda s:s._profiles is not None,constant=True)
    outputs=Property('QVariantList',lambda s:s._rows,notify=changed)
    presets=Property('QStringList',lambda s:list(PRESETS),constant=True)
    activePreset=Property(str,lambda s:s._preset,notify=changed)
    selectedIndex=Property(int,lambda s:next((i for i,r in enumerate(s._devices) if r.key==s._endpoint),-1),notify=changed)
    config=Property('QVariantMap',lambda s:s._cfg,notify=changed)
    status=Property(str,lambda s:s._status,notify=changed)

    @Slot()
    def refresh(self):
        if not self.available:
            return
        try:
            rows=[AudioOutput('test-a','Saida A',True),AudioOutput('test-b','Saida B')] if self._fixture else WindowsMixer().outputs()
        except OSError:
            rows=[]
        self._devices=rows
        self._rows=[dict(name=r.name) for r in rows]
        index=self.selectedIndex
        if index<0:
            index=next((i for i,r in enumerate(rows) if r.default),0 if rows else -1)
        if index<0:
            self._endpoint=''
            self._cfg=builtin('Original')
            self._preset='Original'
            self._status='Nenhuma saida de audio ativa.'
            self.changed.emit()
        else:
            self.select(index)

    @Slot(int,result=bool)
    def select(self,index):
        if not self.available or not 0<=index<len(self._devices):
            return False
        self._endpoint=self._devices[index].key
        self._preset,self._cfg=self._profiles.load(self._endpoint)
        self._status='' if self._fixture else publish(self._devices,self._profiles)
        self.changed.emit()
        return True

    def _save(self,preset,cfg):
        if not self._endpoint:
            return False
        try:
            checked=validate(cfg)
            self._profiles.save(self._endpoint,preset,checked)
        except (OSError,ValueError):
            self._status='Valor invalido ou nao foi possivel salvar.'
            self.changed.emit()
            return False
        self._preset,self._cfg,self._status=preset,checked,('Perfil de teste salvo.' if self._fixture else publish(self._devices,self._profiles))
        self.changed.emit()
        return True

    @Slot(str,result=bool)
    def setPreset(self,name):
        return name in PRESETS and self._save(name,builtin(name))

    @Slot(int,int,float,result=bool)
    def setBand(self,index,field,value):
        if not 0<=index<5 or not 0<=field<3:
            return False
        bands=[v[:] for v in self._cfg['bands']]
        bands[index][field]=value
        return self._save('Personalizado',{**self._cfg,'bands':bands,'bypass':False})

    @Slot(float,result=bool)
    def setPreamp(self,value):
        return self._save('Personalizado',{**self._cfg,'preamp':value,'bypass':False})

    @Slot(bool,result=bool)
    def setBypass(self,value):
        return self._save('Personalizado',{**self._cfg,'bypass':value})
