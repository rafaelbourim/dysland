"""Private pinned-app preference for the new Dock; no launch at import."""
import json
import os
from pathlib import Path
import stat
from tempfile import NamedTemporaryFile

def valid_path(value):
    if type(value) is not str or len(value)>2048:
        return False
    drive,rest=os.path.splitdrive(value)
    return (len(drive)==2 and drive[1]==':' and rest[:1] in ('/','\\')
            and not ':' in rest and Path(value).suffix.lower()=='.exe'
            and '..' not in Path(value).parts)

class Pins:
    limit=24

    def __init__(self,path):
        self.path=Path(path)
        self.items=[]
        try:
            s=self.path.lstat()
            if getattr(s,'st_file_attributes',0)&0x400 or not stat.S_ISREG(s.st_mode) or s.st_size>32768:
                return
            data=json.loads(self.path.read_bytes())
            if type(data) is not list:
                return
            for row in data[:self.limit]:
                if type(row) is dict and set(row)=={'path','title'} and valid_path(row['path']) and type(row['title']) is str:
                    path=os.path.normcase(os.path.normpath(row['path']))
                    if not self.find(path):
                        self.items.append({'path':path,'title':row['title'][:180]})
        except (OSError,ValueError,TypeError):
            return

    def find(self,path):
        return next((row for row in self.items if row['path']==path),None)

    def toggle(self,path,title):
        if not valid_path(path):
            return False
        path=os.path.normcase(os.path.normpath(path))
        previous=list(self.items)
        current=self.find(path)
        if current:
            self.items.remove(current)
        elif len(self.items)<self.limit:
            self.items.append({'path':path,'title':title[:180]})
        else:
            return False
        scratch=None
        try:
            with NamedTemporaryFile(dir=self.path.parent,prefix='pins-',suffix='.tmp',delete=False) as f:
                scratch=Path(f.name)
                f.write(json.dumps(self.items,ensure_ascii=False,separators=(',',':')).encode())
                f.flush()
                os.fsync(f.fileno())
            os.replace(scratch,self.path)
        except OSError:
            self.items=previous
            return False
        finally:
            if scratch:
                scratch.unlink(missing_ok=True)
        return True

if __name__=='__main__':
    import tempfile
    with tempfile.TemporaryDirectory(prefix='luma-tests-') as tmp:
        file=Path(tmp)/'dock-pins.json'
        p=Pins(file)
        assert p.toggle(r'C:\Windows\notepad.exe','Bloco de Notas')
        assert Pins(file).items==p.items
        assert not p.toggle(r'\\untrusted\host\app.exe','blocked')
        assert not p.toggle(r'C:\file.exe:stream','blocked')
        assert p.toggle(r'C:\WINDOWS\Notepad.exe','Bloco')
        assert not Pins(file).items
    print('LUMA_DOCK_PIN_PERSISTENCE_OK')
