"""Local, incremental PCM journal. No Qt, microphone, recognizer or network."""
import json
import os
from pathlib import Path
import struct
import stat
import ctypes
import uuid
from datetime import datetime

RATE = 48000
FRAME = 2
MAX_FRAMES = RATE * 7200
RESERVE = 64 * 1024 * 1024

def header(size):
    return struct.pack('<4sI4s4sIHHIIHH4sI', b'RIFF', size+36, b'WAVE', b'fmt ',16,1,1,RATE,RATE*FRAME,FRAME,16,b'data',size)

def sync_dir(path):
    if os.name=="nt": return
    fd=os.open(path,os.O_RDONLY | os.O_DIRECTORY)
    try: os.fsync(fd)
    finally: os.close(fd)

def atomic_json(path, data):
    path=Path(path);temp=path.with_name('.'+path.name+'.'+uuid.uuid4().hex)
    try:
        with open(os.open(temp,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),'w') as f:
            json.dump(data,f,ensure_ascii=False);f.flush();os.fsync(f.fileno())
        os.replace(temp,path);sync_dir(path.parent)
    finally:
        temp.unlink(missing_ok=True)

def require_local_folder(folder):
    folder=Path(folder)
    if not folder.is_absolute() or len(folder.drive)!=2 or folder.drive[1] != ':':
        raise ValueError('Escolha uma pasta local.')
    if ctypes.windll.kernel32.GetDriveTypeW(folder.anchor) != 3:
        raise ValueError('Apenas particoes locais fixas nesta previa.')
    for parent in (folder,*folder.parents):
        if parent.exists():
            info=parent.lstat()
            if not stat.S_ISDIR(info.st_mode) or info.st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT:
                raise ValueError('O destino nao pode ser redirecionado.')

def inspect_wav(path, expected_frames=None):
    """Verify our exact PCM container, not just a parsable (possibly truncated) header."""
    path=Path(path)
    fd=os.open(path,os.O_RDONLY|getattr(os,"O_NOFOLLOW",0)|getattr(os,"O_CLOEXEC",0)|getattr(os,"O_BINARY",0))
    try:
        info=os.fstat(fd)
        import stat
        if not stat.S_ISREG(info.st_mode) or (hasattr(os,"getuid") and info.st_uid!=os.getuid()):raise ValueError('Arquivo de áudio inválido.')
        h=os.read(fd,44)
        if len(h)!=44:raise ValueError('Cabeçalho WAV incompleto.')
        size=struct.unpack('<I',h[40:44])[0]
        if h!=header(size) or size%FRAME or not size or size>MAX_FRAMES*FRAME or info.st_size!=44+size:
            raise ValueError('WAV incompleto ou incompatível; não confirmado como salvo.')
        if expected_frames is not None and size//FRAME!=expected_frames:raise ValueError('Duração do arquivo não confere.')
        return dict(frames=size//FRAME,duration=size/(RATE*FRAME),identity=[info.st_dev,info.st_ino,info.st_size,info.st_mtime_ns])
    finally:os.close(fd)

class RecordingFile:
    def __init__(self, folder, session=None):
        folder=Path(folder)
        if not folder.is_absolute():raise ValueError('Destino precisa ser absoluto.')
        require_local_folder(folder)
        folder.mkdir(parents=True,exist_ok=True,mode=0o700)
        if folder.is_symlink():raise ValueError('Escolha uma pasta, não um link simbólico.')
        self.session=session or uuid.uuid4().hex
        self.path=folder/('.luma-recording-'+self.session+'.partial')
        self.final=folder/('Gravação '+datetime.now().strftime('%Y-%m-%d %H-%M-%S')+' '+self.session[:8]+'.wav')
        self.file=open(os.open(self.path,os.O_RDWR|os.O_CREAT|os.O_EXCL|getattr(os,"O_NOFOLLOW",0)|getattr(os,"O_BINARY",0),0o600),'w+b',buffering=0)
        self.size=0;self.tail=b''
        try:self.checkpoint()
        except BaseException:self.file.close();raise

    @property
    def frames(self):return self.size//FRAME

    def append(self,data):
        data=self.tail+data;length=min(len(data)//FRAME*FRAME,(MAX_FRAMES-self.frames)*FRAME)
        self.tail=data[length:] if len(data)-length<FRAME else b''
        view=memoryview(data)[:length]
        while view:
            n=self.file.write(view)
            if not n:raise OSError('Escrita interrompida.')
            self.size+=n;view=view[n:]
        return data[:length]

    def checkpoint(self):
        self.file.seek(0)
        view=memoryview(header(self.size//FRAME*FRAME))
        while view:
            n=self.file.write(view)
            if not n:raise OSError('Cabeçalho não pôde ser escrito.')
            view=view[n:]
        self.file.seek(0,2);os.fsync(self.file.fileno())

    def finish(self):
        self.size=self.size//FRAME*FRAME
        self.file.truncate(44+self.size);self.checkpoint();self.file.close()
        if not self.size:
            self.path.unlink(missing_ok=True);raise ValueError('Nenhum áudio recebido; nenhum arquivo salvo.')
        # link() is atomic and refuses replacement; temp and destination share a filesystem.
        inspect_wav(self.path,self.frames)
        os.link(self.path,self.final);sync_dir(self.path.parent)
        inspect_wav(self.final,self.frames)
        self.path.unlink();sync_dir(self.path.parent)
        return str(self.final)

    def discard(self):
        if not self.file.closed:self.file.close()
        self.path.unlink(missing_ok=True);sync_dir(self.path.parent)

    def close(self):
        if not self.file.closed:
            try:self.checkpoint()
            finally:self.file.close()

    @classmethod
    def recover(cls,path):
        path=Path(path)
        if path.is_symlink() or path.lstat().st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT or not path.name.startswith('.luma-recording-') or path.suffix!='.partial':raise ValueError('Parcial inválido.')
        obj=cls.__new__(cls);obj.path=path;obj.session=uuid.uuid4().hex;obj.tail=b''
        obj.final=path.with_name('Gravação recuperada '+datetime.now().strftime('%Y-%m-%d %H-%M-%S')+' '+obj.session[:8]+'.wav')
        obj.file=open(os.open(path,os.O_RDWR|getattr(os,"O_NOFOLLOW",0)|getattr(os,"O_BINARY",0)),'r+b',buffering=0)
        h=obj.file.read(44)
        if len(h)!=44 or h[:4]!=b'RIFF' or h[8:12]!=b'WAVE' or h[12:16]!=b'fmt ' or h[20:36]!=header(0)[20:36]:
            obj.file.close();raise ValueError('Cabeçalho de recuperação inválido.')
        obj.size=min(MAX_FRAMES*FRAME,max(0,os.fstat(obj.file.fileno()).st_size-44)//FRAME*FRAME)
        return obj
