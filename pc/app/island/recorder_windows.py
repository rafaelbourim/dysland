"""A Windows recording candidate that intentionally has only a synthetic source."""
import math, shutil, struct
from PySide6.QtCore import QObject, QTimer, Signal, Slot, Property
from .audio_recording_store import RecordingFile, RATE, MAX_FRAMES, RESERVE

class SyntheticPCM:
    def __init__(self):
        self.is_open=False
        self.chunk=struct.pack('<4800h',*(round(280*math.sin(2*math.pi*440*i/RATE)) for i in range(4800)))
    def start(self):
        self.is_open=True
    def stop(self):
        self.is_open=False
    def read(self):
        return self.chunk if self.is_open else b''

class Recorder(QObject):
    changed=Signal()
    def __init__(self,parent=None,folder=None,*,source=None):
        super().__init__(parent)
        self.folder=folder
        self.source=(source if source is not None else SyntheticPCM()) if folder else None
        self.phase='idle'
        self.result=''
        self.frames=0
        self._file=None
        self._message=''
        self._timer=QTimer(self,interval=100)
        self._timer.timeout.connect(self.tick)

    available=Property(bool,lambda s:s.source is not None,constant=True)
    active=Property(bool,lambda s:s.phase in ('recording','paused'),notify=changed)
    captured=Property(float,lambda s:s.frames/RATE,notify=changed)
    running=Property(bool,lambda s:s.phase=='recording',notify=changed)
    state=Property(str,lambda s:s.phase,notify=changed)
    status=Property(str,lambda s:s._message,notify=changed)
    
    @Slot(result=bool)
    def start(self):
        if not self.available or self._file is not None or self.active:
            return False
        try:
            self._file=RecordingFile(self.folder)
            if shutil.disk_usage(self.folder).free<RESERVE:
                self._file.discard()
                self._file=None
                raise OSError('Reserva insuficiente')
        except (OSError,ValueError):
            self._message='Nao foi possivel iniciar a gravacao local.'
            self.changed.emit()
            return False
        self.frames=0
        self.result=''
        self._message=''
        try:
            self.source.start()
        except OSError:
            failed,self._file=self._file,None
            try:failed.discard()
            except OSError:pass
            self._message='A entrada escolhida nao iniciou a captura.'
            self.changed.emit()
            return False
        self.phase='recording'
        self._timer.start()
        self.changed.emit()
        return True

    def tick(self):
        if not self.running or not self._file:
            return
        try:
            before=self._file.frames
            self._file.append(self.source.read())
            self.frames=self._file.frames
            if self.frames//(5*RATE)>before//(5*RATE):
                self._file.checkpoint()
            if self.frames>=MAX_FRAMES:
                self.finish()
        except OSError:
            self._close_source()
            self.phase='interrupted'
            self._message='Falha na escrita. O parcial foi preservado.'
            try:
                self._file.close()
            except OSError:
                pass
            self._file=None
        self.changed.emit()

    def _close_source(self):
        self._timer.stop()
        if self.source:
            try:
                self.source.stop()
                drain=getattr(self.source,'drain',None)
                if self._file and drain:
                    self._file.append(drain())
                    self.frames=self._file.frames
            except OSError:
                self._message='O Windows nao confirmou a liberacao da entrada.'
                return False
        return True

    @Slot(result=bool)
    def pause(self):
        if not self.running:
            return False
        if not self._close_source():
            self.phase='interrupted'
            if self._file:
                try:self._file.close()
                except OSError:pass
                self._file=None
            self.changed.emit()
            return False
        self.phase='paused'
        self.changed.emit()
        return True

    @Slot(result=bool)
    def resume(self):
        if self.phase!='paused':
            return False
        try:
            self.source.start()
        except OSError:
            self._message='A mesma entrada nao esta disponivel. O trecho permanece pausado.'
            self.changed.emit()
            return False
        self._timer.start()
        self.phase='recording'
        self.changed.emit()
        return True

    @Slot(result=bool)
    def finish(self):
        if not self.active or not self._file:
            return False
        released=self._close_source()
        journal,self._file=self._file,None
        try:
            if not released:
                raise OSError('Entrada nao liberada; parcial preservado.')
            self.result=journal.finish()
            self.phase='saved'
            return True
        except (OSError,ValueError):
            try:
                journal.close()
            except OSError:
                pass
            self._message='Arquivo nao publicado.'
            self.phase='interrupted'
            return False
        finally:
            self.changed.emit()

    @Slot(result=bool)
    def discard(self):
        if self.phase!='paused' or not self._file:
            return False
        self._close_source()
        try:
            self._file.discard()
        except OSError:
            self._message='Nao foi possivel descartar o parcial.'
            self.changed.emit()
            return False
        self._file=None
        self.frames=0
        self.phase='idle'
        self.changed.emit()
        return True

    @Slot()
    def close(self):
        if self.active:
            self.finish()
        else:
            self._close_source()
