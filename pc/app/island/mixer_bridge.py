"""Isolated per-application mixer: no write without an explicit valid UI command."""
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from PySide6.QtCore import QObject, Property, Signal, Slot, QTimer, QUrl
from PySide6.QtGui import QDesktopServices
from .audio_mixer import AudioOutput, Session, WindowsMixer, valid_volume

class FixtureMixer:
    def __init__(self):
        self.rows = [Session(('test','a'), 'Player de ensaio', .54, False),
                     Session(('test','b'), 'Navegador de ensaio', .82, False)]
        self.extra_outputs = []
    def outputs(self):
        return [AudioOutput('test','Saida de ensaio A',True), AudioOutput('other','Saida de ensaio B')] + self.extra_outputs
    def list(self, output=None):
        return [r for r in self.rows if not output or r.key[0]==output]
    def change(self, key, field, value, output=None):
        matches = [i for i,r in enumerate(self.rows) if r.key == key and (not output or r.key[0]==output)]
        if len(matches) != 1:
            return False
        i = matches[0]
        r = self.rows[i]
        self.rows[i] = Session(key, r.name, value if field == 'volume' else r.volume,
                               bool(value) if field == 'muted' else r.muted)
        return True

class MixerBridge(QObject):
    changed = Signal()
    rowsChanged = Signal()
    outputsChanged = Signal()
    completed = Signal(object)

    def __init__(self, parent=None, mode='disabled', backend=None, open_url=None):
        super().__init__(parent)
        self._mode = mode
        self._backend = backend or (FixtureMixer() if mode=='fixture' else WindowsMixer(mode=='native'))
        self._open_url = open_url or (QDesktopServices.openUrl if mode == 'native' else None)
        self._outputs = []
        self._output_keys = {}
        self._output_serial = 0
        self._selected_output = None
        self._active = False
        self._closed = False
        self._busy = False
        self._rows = []
        self._keys = {}
        self._serial = 0
        self._status = ''
        self._epoch = 0
        self._pool = ThreadPoolExecutor(max_workers=1, thread_name_prefix='LumaMixer') if mode!='disabled' else None
        self.completed.connect(self._finish)
        self._timer = QTimer(self, interval=1200)
        self._timer.timeout.connect(self.refresh)

    available = Property(bool, lambda s:s._mode!='disabled', constant=True)
    writable = Property(bool, lambda s:s._mode in ('fixture','native'), constant=True)
    rows = Property('QVariantList', lambda s:s._rows, notify=rowsChanged)
    status = Property(str, lambda s:s._status, notify=changed)
    outputs = Property('QVariantList', lambda s:s._outputs, notify=outputsChanged)
    hasWindowsSettings = Property(bool, lambda s:s._open_url is not None, notify=outputsChanged)
    @Slot(result=bool)
    def openWindowsMixer(self):
        # Manual handoff; this never changes a Windows setting programmatically.
        return bool(self._active and self._open_url and self._open_url(QUrl('ms-settings:apps-volume')))

    @Slot(int, result=bool)
    def selectOutput(self, token):
        if not self._active or (token and token not in self._output_keys):
            return False
        new = self._output_keys.get(token)
        if new != self._selected_output:
            self._selected_output = new
            self._epoch += 1
            self._keys, self._rows = {}, []
            self.rowsChanged.emit()
            self.refresh()
            self.outputsChanged.emit()
        return True
    busy = Property(bool, lambda s:s._busy, notify=changed)

    @Slot(bool)
    def setOpen(self, active):
        active = active and self.available and not self._closed
        if self._active == active:
            return
        self._active = active
        self._epoch += 1
        # Closing and reopening invalidates earlier click targets.
        self._rows, self._keys, self._status = [], {}, ''
        self.rowsChanged.emit()
        if active:
            self._timer.start()
            self.refresh()
        else:
            self._timer.stop()
        self.changed.emit()

    def _submit(self, key=None, field=None, value=None):
        if self._closed or self._busy or not self._active:
            return False
        self._busy = True
        self.changed.emit()
        epoch = self._epoch
        output = self._selected_output
        def run():
            try:
                outputs = self._backend.outputs()
                if output is not None and not any(o.key==output for o in outputs):
                    return epoch, [], outputs, True, 'A sa\u00edda escolhida deixou de estar dispon\u00edvel.'
                ok = key is None or self._backend.change(key, field, value, output)
                default = next((o.key for o in outputs if o.default),None)
                sessions = self._backend.list(output if output is not None else default) if (output or default) else []
                return epoch, sessions, outputs, False, '' if ok else 'A sess\u00e3o de \u00e1udio mudou. Tente novamente.'
            except (OSError, ValueError):
                return epoch, [], None, False, 'Não foi possível ler o áudio desta saída.'
        def finished(future):
            if not self._closed and not future.cancelled():
                self.completed.emit(future.result())
        self._pool.submit(run).add_done_callback(finished)
        return True

    @Slot()
    def refresh(self):
        self._submit()

    @Slot(int, float, result=bool)
    def setVolume(self, token, value):
        return valid_volume(value) and self._command(token, 'volume', value)

    @Slot(int, bool, result=bool)
    def setMuted(self, token, value):
        return self._command(token, 'muted', value)

    def _command(self, token, field, value):
        return self.writable and token in self._keys and self._submit(self._keys[token], field, value)

    @Slot(object)
    def _finish(self, result):
        self._busy = False
        epoch, sessions, outputs, removed, status = result
        if self._closed:
            return
        if epoch != self._epoch:
            if self._active:
                self.refresh()
            return
        if removed:
            self._selected_output = None
        if outputs is not None:
            old_output_tokens = {key:token for token,key in self._output_keys.items()}
            device_rows, device_keys = [], {}
            for item in outputs:
                token = old_output_tokens.get(item.key)
                if token is None:
                    self._output_serial += 1
                    token = self._output_serial
                device_keys[token] = item.key
                device_rows.append(dict(token=token,name=item.name,defaultOutput=item.default,
                                        selected=item.key==self._selected_output))
            if self._outputs != device_rows:
                self._outputs, self._output_keys = device_rows, device_keys
                self.outputsChanged.emit()
        old = {key:token for token,key in self._keys.items()}
        counts = Counter(r.key for r in sessions)
        result, keys = [], {}
        for session in sorted(sessions, key=lambda r:(r.name.casefold(),r.key)):
            if counts[session.key]!=1:
                continue
            token = old.get(session.key)
            if token is None:
                self._serial += 1
                token = self._serial
            keys[token] = session.key
            result.append(dict(token=token,name=session.name,volume=session.volume,muted=session.muted))
        self._keys, self._status = keys, status
        if self._rows != result:
            self._rows = result
            self.rowsChanged.emit()
        self.changed.emit()

    @Slot()
    def close(self):
        self._closed = True
        self._timer.stop()
        if self._pool:
            self._pool.shutdown(wait=False, cancel_futures=True)
