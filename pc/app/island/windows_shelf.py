"""Windows local-only reference shelf. Never deletes original files."""
import hashlib, json, os, stat
from pathlib import Path
from tempfile import NamedTemporaryFile
from PySide6.QtCore import QObject, Property, Signal, Slot, QUrl
from PySide6.QtGui import QDesktopServices

BLOCKED_OPEN = set('.exe .com .cmd .bat .ps1 .lnk .url .msi .scr .reg .vbs .js .jse .wsf .hta .pif .appref-ms .cpl .sys .py .pyw .sh'.split())

def fingerprint(path):
    if not path.is_absolute() or len(path.drive)!=2 or not path.drive[0].isalpha() or path.drive[1]!=':' or any(':' in part for part in path.parts[1:]):
        return None
    try:
        for item in [path,*path.parents]:
            s = item.lstat()
            if (getattr(s,'st_file_attributes',0) & stat.FILE_ATTRIBUTE_REPARSE_POINT) or item.is_symlink():
                return None
        st = path.lstat()
        if not stat.S_ISREG(st.st_mode):
            return None
        return (st.st_dev,st.st_ino,st.st_size,st.st_mtime_ns)
    except OSError:
        return None

class WindowsShelf(QObject):
    changed=Signal()
    def __init__(self,parent,path=None,opener=None):
        super().__init__(parent)
        self.store=Path(path) if path else None
        self.opener=opener or QDesktopServices.openUrl
        self.entries={}
        self._status=''
        if self.store:
            try:
                data=json.loads(self.store.read_text(encoding='utf-8'))
                for row in data[:128]:
                    p=Path(row['path'])
                    i=row['identity']
                    if p.is_absolute() and len(i)==4 and all(type(n) is int for n in i):
                        self.entries[self.key(p)] = (p,tuple(i))
            except FileNotFoundError:
                pass
            except (TypeError,ValueError,KeyError,OSError):
                self._status='Nao foi possivel recuperar a prateleira local.'

    @staticmethod
    def key(path):
        return hashlib.sha256(str(path).casefold().encode()).hexdigest()

    @Property('QVariantList',notify=changed)
    def rows(self):
        return [dict(key=key,name=p.name,valid=fingerprint(p)==i,canOpen=p.suffix.lower() not in BLOCKED_OPEN)
                for key,(p,i) in self.entries.items()]

    @Property(str,notify=changed)
    def status(self):
        return self._status

    def save(self, entries):
        temp=None
        try:
            if self.store:
                self.store.parent.mkdir(parents=True,exist_ok=True)
                with NamedTemporaryFile(mode='w',dir=self.store.parent,delete=False,encoding='utf-8') as f:
                    temp=Path(f.name)
                    json.dump([dict(path=str(p),identity=i) for p,i in entries.values()],f)
                    f.flush()
                    os.fsync(f.fileno())
                os.replace(temp,self.store)
            self.entries=entries
            self.changed.emit()
            return True
        except OSError:
            self._status='Nao foi possivel salvar a prateleira.'
            self.changed.emit()
            return False
        finally:
            if temp:
                temp.unlink(missing_ok=True)

    @Slot('QVariantList',result=int)
    def addReferences(self,urls):
        if hasattr(urls,'toVariant'):
            urls=urls.toVariant()
        out=self.entries.copy()
        added=0
        for value in urls[:128]:
            url=value if isinstance(value,QUrl) else QUrl(str(value))
            if not url.isLocalFile() or url.host() not in ('','localhost'):
                continue
            p=Path(url.toLocalFile())
            i=fingerprint(p)
            key=self.key(p)
            if i is None or (key not in out and len(out)>=128):
                continue
            out[key]=(p,i)
            added+=1
        self._status='' if added else 'Escolha arquivos locais regulares.'
        if not added:
            self.changed.emit()
        return added if added and self.save(out) else 0

    @Slot(str,result=bool)
    def removeReference(self,key):
        if key not in self.entries:
            return False
        updated=self.entries.copy()
        del updated[key]
        self._status=''
        return self.save(updated)

    def event_reference(self,key):
        p,i=self.entries.get(key,(None,None))
        if p is None or fingerprint(p)!=i or p.suffix.lower() in BLOCKED_OPEN:
            raise ValueError('Arquivo alterado, indisponivel ou nao permitido.')
        return dict(path=str(p),name=p.name,identity=list(i))

    def open_event_reference(self,reference):
        path=Path(reference['path'])
        if fingerprint(path)!=tuple(reference['identity']) or path.suffix.lower() in BLOCKED_OPEN:
            raise ValueError('O arquivo vinculado mudou ou esta indisponivel.')
        return str(path)

    @Slot(str,result=bool)
    def openPath(self,file_path):
        path=Path(file_path)
        if fingerprint(path) is None or path.suffix.lower() in BLOCKED_OPEN:
            return False
        return bool(self.opener(QUrl.fromLocalFile(str(path))))

    @Slot(str,result=bool)
    def openReference(self,key):
        try:
            return self.openPath(self.open_event_reference(self.event_reference(key)))
        except ValueError:
            self._status='O original mudou ou esta indisponivel.'
            self.changed.emit()
            return False
