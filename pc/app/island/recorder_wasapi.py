"""Explicit Windows capture source. Probing format never initializes capture."""
from __future__ import annotations
import ctypes as c
import math,struct
from uuid import UUID
from ctypes import wintypes as w
from contextlib import contextmanager
from threading import Event, Thread
from queue import Queue, Empty, Full
from .audio_mixer import _COM, WindowsMixer

RATE=48000
FRAME_WIDTH=2
SFALSE=1
SILENT=2
DISCONTINUITY=1
IAUDIO_CLIENT='1CB9AD4C-DBFA-4c32-B178-C2F568A703B2'
CAPTURE_CLIENT='C8ADBD64-E71E-48a0-A4DE-185C395CD317'

class Format(c.Structure):
    _pack_=1
    _fields_=[('tag',w.WORD),('channels',w.WORD),('samples',w.DWORD),('bytes_per_second',w.DWORD),
              ('align',w.WORD),('bits',w.WORD),('appendix',w.WORD)]

def _format():
    return Format(1,1,RATE,RATE*FRAME_WIDTH,FRAME_WIDTH,16,0)

def mix_descriptor(raw):
    if len(raw)<18:raise ValueError('Formato incompleto.')
    fmt=Format.from_buffer_copy(raw)
    tag=fmt.tag
    if tag==0xfffe:
        if len(raw)<40:raise ValueError('Formato extensivel incompleto.')
        subtype=UUID(bytes_le=raw[24:40])
        if subtype==UUID('00000003-0000-0010-8000-00AA00389B71'):tag=3
        elif subtype==UUID('00000001-0000-0010-8000-00AA00389B71'):tag=1
    return int(fmt.samples),int(fmt.channels),int(fmt.bits),int(tag),int(fmt.align)

def convertible(raw):
    rate,channels,bits,tag,align=mix_descriptor(raw)
    return rate==RATE and channels in (1,2) and (tag,bits) in ((1,16),(3,32)) and align==channels*bits//8

def mono_pcm(raw,payload):
    if not convertible(raw):raise ValueError('Formato nativo nao conversivel nesta previa.')
    _,channels,bits,tag,align=mix_descriptor(raw)
    if len(payload)%align:raise ValueError('Pacote com quadro incompleto.')
    if channels==1 and tag==1:return payload
    out=bytearray()
    for frame in struct.iter_unpack('<'+('f' if tag==3 else 'h')*channels,payload):
        if tag==3:
            value=sum((sample if math.isfinite(sample) else 0.0) for sample in frame)/channels
            value=round(max(-1.0,min(1.0,value))*32767)
        else:
            value=round(sum(frame)/channels)
        out.extend(struct.pack('<h',value))
    return bytes(out)

class Wasapi:
    def inputs(self):
        return WindowsMixer().inputs_metadata()
    @contextmanager
    def _client(self,endpoint):
        if not endpoint or not any(row.key==endpoint for row in self.inputs()):
            raise OSError('A entrada escolhida nao esta disponivel.')
        with _COM() as api, api.create() as enum, api.device(enum,endpoint) as device:
            if api.value(device,6,w.DWORD)!=1:
                raise OSError('A entrada escolhida mudou ou foi desconectada.')
            iid=api.guid(IAUDIO_CLIENT)
            with api.out(device,3,(c.c_void_p,w.DWORD,c.c_void_p),c.byref(iid),23,None) as client:
                yield api,client
    @staticmethod
    def _check_format(api,client):
        mode=_format();closest=c.c_void_p()
        try:
            status=api.call(client,7,(c.c_int,c.POINTER(Format),c.POINTER(c.c_void_p)),0,c.byref(mode),c.byref(closest))
            if status<0:api.check(status)
            return status==0
        finally:
            if closest:api.ole.CoTaskMemFree(closest)

    @staticmethod
    def _mix_format(api,client):
        pointer=api.value(client,8,c.c_void_p)
        if not pointer:raise OSError('Formato nativo ausente.')
        try:
            header=Format.from_buffer_copy(c.string_at(pointer,18))
            if header.appendix>64:raise ValueError('Formato nativo inesperado.')
            return c.string_at(pointer,18+header.appendix)
        finally:
            api.ole.CoTaskMemFree(pointer)

    def probe(self,endpoint):
        with self._client(endpoint) as (api,client):
            exact=self._check_format(api,client)
            native=self._mix_format(api,client)
            return exact,convertible(native),mix_descriptor(native)

    @contextmanager
    def stream(self,endpoint):
        with self._client(endpoint) as (api,client):
            exact=self._check_format(api,client)
            raw=bytes(_format()) if exact else self._mix_format(api,client)
            if not convertible(raw):
                raise OSError('Formato de entrada nao suportado sem alterar configuracoes do Windows.')
            width=mix_descriptor(raw)[4]
            mode=c.create_string_buffer(raw)
            api.check(api.call(client,3,(c.c_int,w.DWORD,c.c_longlong,c.c_longlong,c.c_void_p,c.c_void_p),
                               0,0,1_000_000,0,c.byref(mode),None))
            iid=api.guid(CAPTURE_CLIENT)
            with api.out(client,14,(c.c_void_p,),c.byref(iid)) as stream:
                api.check(api.call(client,10,()))
                try:
                    yield lambda: mono_pcm(raw,self._packet(api,stream,width))
                finally:
                    api.check(api.call(client,11,()))

    @staticmethod
    def _packet(api,stream,width):
        if not api.value(stream,5,w.UINT):
            return b''
        ptr=c.c_void_p(); frames=w.UINT(); flags=w.DWORD()
        sig=(c.POINTER(c.c_void_p),c.POINTER(w.UINT),c.POINTER(w.DWORD),c.c_void_p,c.c_void_p)
        result=api.call(stream,3,sig,c.byref(ptr),c.byref(frames),c.byref(flags),None,None)
        api.check(result)
        if not frames.value:
            return b''
        try:
            if flags.value&DISCONTINUITY:
                raise OSError('Descontinuidade no fluxo de captura; trecho preservado.')
            if flags.value&SILENT:
                return bytes(frames.value*width)
            if not ptr:
                raise OSError('Pacote de captura sem dados.')
            return c.string_at(ptr,frames.value*width)
        finally:
            api.check(api.call(stream,4,(w.UINT,),frames.value))

class ExplicitSource:
    """Runs Core Audio on a disposable worker; never starts from a probe."""
    def __init__(self,endpoint,*,allow_capture=False,backend=None):
        if not isinstance(endpoint,str) or not endpoint:
            raise ValueError('Selecione uma entrada explicitamente.')
        self.endpoint=endpoint
        self.authorized=allow_capture is True
        self.backend=backend or Wasapi()
        self._thread=None
        self._stop=Event()
        self._ready=Event()
        self._queue=Queue(maxsize=200)
        self._error=None
    @property
    def is_open(self):
        return bool(self._thread and self._thread.is_alive() and not self._stop.is_set() and self._error is None)
    def start(self):
        if not self.authorized:
            raise OSError('Captura nativa nao foi autorizada para este ensaio.')
        if self._thread and self._thread.is_alive():
            raise OSError('A captura anterior ainda nao liberou a entrada.')
        self._stop.clear()
        self._ready.clear()
        self._queue=Queue(maxsize=200)
        self._error=None
        self._thread=Thread(target=self._capture,daemon=True,name='Luma-WASAPI')
        self._thread.start()
        if not self._ready.wait(1.5) or self._error:
            error=self._error
            self.stop()
            raise OSError(str(error) if error else 'Tempo excedido na abertura da entrada.')
    def _capture(self):
        try:
            with self.backend.stream(self.endpoint) as packet:
                self._ready.set()
                while not self._stop.is_set():
                    payload=packet()
                    if payload:
                        try:self._queue.put_nowait(payload)
                        except Full:raise OSError('Fila de captura cheia; trecho preservado.')
                    else:self._stop.wait(.01)
        except (OSError,ValueError) as err:
            self._error=err
        finally:
            self._ready.set()
    def read(self):
        if self._error:
            raise OSError(str(self._error))
        return self.drain()
    def drain(self):
        data=[]
        while True:
            try:data.append(self._queue.get_nowait())
            except Empty:return b''.join(data)
    def stop(self):
        self._stop.set()
        if self._thread:
            self._thread.join(2)
            if self._thread.is_alive():
                raise OSError('Windows ainda nao liberou a entrada.')
            self._thread=None
