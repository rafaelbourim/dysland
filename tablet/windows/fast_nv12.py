"""Transport owned pixel buffers only to the local converter built from our source."""
import hashlib
import subprocess
from pathlib import Path

CONVERTER_NAME='GdiNv12ConvertAdaptive.exe'

class LocalNv12:
    def __init__(self,geometry,*,path=None,expected=None):
        w,h=geometry.width,geometry.height
        if not (64<=min(w,h)<=720 and max(w,h)<=1280 and w%2==h%2==0):
            raise ValueError('Invalid conversion geometry')
        path=(path or Path(__file__).with_name(CONVERTER_NAME)).resolve(strict=True)
        if expected is None:
            expected=path.with_name(path.name+".sha256").read_text(encoding="ascii").strip()
        if hashlib.sha256(path.read_bytes()).hexdigest()!=expected:
            raise OSError('Local converter hash mismatch')
        self.in_len=w*h*4;self.out_len=w*h*3//2
        self.process=subprocess.Popen([str(path),str(w),str(h)],stdin=subprocess.PIPE,stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,creationflags=subprocess.CREATE_NO_WINDOW)
    def convert(self,data):
        if self.process is None:raise OSError('Converter is closed')
        if type(data) is not bytes or len(data)!=self.in_len:raise ValueError('Wrong RGB32 length')
        self.process.stdin.write(data);self.process.stdin.flush()
        result=self.process.stdout.read(self.out_len)
        if len(result)!=self.out_len:raise OSError('Converter exited early')
        return result
    def close(self):
        if self.process is None:return
        proc=self.process;self.process=None
        try:proc.stdin.close()
        finally:
            try:proc.wait(1)
            except subprocess.TimeoutExpired:
                proc.kill();proc.wait(1)
            finally:proc.stdout.close()
    def __enter__(self):return self
    def __exit__(self,*exc):self.close()
