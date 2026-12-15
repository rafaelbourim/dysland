"""Read the already synchronized agenda without opening the credential store."""
import json, os, sqlite3, sys, time
from contextlib import closing
from datetime import datetime
from pathlib import Path
from urllib.parse import urlparse

def read_cache(path, first=None, now=None, zone="America/Sao_Paulo"):
    try:
        with closing(sqlite3.connect(Path(path).as_uri()+'?mode=ro',uri=True,timeout=.2)) as db:
            row=None
            if first is not None:
                from .agenda_read_sync import service_name
                row=db.execute('SELECT success,error,payload FROM sources WHERE service=?',(service_name(first,zone),)).fetchone()
            if row is None:
                row=db.execute('SELECT success,error,payload FROM sources WHERE service=?',('calendar',)).fetchone()
        if not row: return {'items':[],'status':'Agenda ainda não sincronizada','stale':True}
        data=json.loads(row[2]);
        if not isinstance(data,dict) or not isinstance(data.get('items'),list): raise ValueError()
        clock=time.time() if now is None else now
        stale=bool(row[1]) or not row[0] or clock-row[0]>7200
        status='Reconecte o Google para atualizar' if row[1]=='reauthorization_required' else ('Agenda desatualizada' if stale else 'Agenda sincronizada')
        data.update(stale=stale,status=status,error_code=row[1] or '')
        return data
    except (OSError,sqlite3.Error,ValueError,TypeError): return {'items':[],'status':'Agenda indisponível','stale':True}

def upcoming(data,now):
    result=[]
    for item in data.get('items',[]):
        try:
            start=datetime.fromisoformat(item['date']).timestamp();end=datetime.fromisoformat(item['end']).timestamp()
            if end<=now or end<=start: continue
            active=start<=now<end
            result.append(dict(key=item['source_id'],title=str(item.get('title') or 'Aula')[:200],
                start=start,end=end,active=active,seconds=int(now-start if active else start-now),
                status='Horário da aula' if active else 'Próxima aula',allDay=bool(item.get('all_day')),stale=bool(data.get('stale')),
                timeLabel=datetime.fromtimestamp(start).astimezone().strftime('%d/%m %H:%M %Z'),overlapCount=0,
                url=item.get('url',''),meetingUrl=item.get('meeting_url','')))
        except (KeyError,ValueError,TypeError,OverflowError): continue
    for row in result:
        if not row['allDay']:
            row['overlapCount']=sum(other['key']!=row['key'] and not other['allDay'] and other['start']<row['end'] and row['start']<other['end'] for other in result)
    return sorted(result,key=lambda r:r['start'])

from datetime import date,timedelta
from zoneinfo import ZoneInfo
from PySide6.QtCore import QObject,Signal,Slot,Property,QTimer,QProcess,QUrl
from PySide6.QtGui import QDesktopServices
from .agenda_model import calendar_zone,system_zone,layout,normalized,adapt_cache,form,MONTHS,WEEKDAYS

class IslandAgenda(QObject):
    changed=Signal();clockChanged=Signal();fileRequested=Signal(str)
    def __init__(self,parent=None,path=None,autostart=True,transfers=None,links_path=None):
        super().__init__(parent)
        self.path=path or Path(os.environ.get('XDG_STATE_HOME',str(Path.home()/'.local/state')))/'luma/google/context.sqlite3'
        self.transfers=transfers
        self.links_path=Path(links_path) if links_path else Path(self.path).parent/'agenda-files.json'
        try:
            self.links=json.loads(self.links_path.read_text())
            if not isinstance(self.links,dict):self.links={}
            self.links={k:v for k,v in self.links.items() if isinstance(k,str) and isinstance(v,dict)
                and isinstance(v.get('path'),str) and isinstance(v.get('name'),str)
                and isinstance(v.get('identity'),list) and len(v['identity'])==4
                and all(type(n) is int for n in v['identity'])}
        except (OSError,ValueError):self.links={}
        self.zone=system_zone();self._date=datetime.now(calendar_zone(self.zone)).date();self._mode='day';self._query='';self._selected=''
        self._page='grid';self._detail={};self._draft={};self._original={};self._review={};self._scope='event';self._message='';self._busy=False;self._gesture=False;self._writable=False;self._uncertain=False
        self.data=read_cache(self.path);self.data.update(stale=True,status='Agenda local · período ainda não atualizado');self.raw=adapt_cache(self.data.get('items',[]));self._activity_raw=list(self.raw);self._days=[];self._month=self._date.replace(day=1)
        self.worker=QProcess(self);self.worker.finished.connect(self.received)
        self.deadline=QTimer(self,singleShot=True,interval=60000);self.deadline.timeout.connect(self.worker.kill)
        self.poll=QTimer(self,interval=120000);self.poll.timeout.connect(self.background_refresh)
        self.clock=QTimer(self,interval=1000);self.clock.timeout.connect(self.clockChanged);self.clock.start()
        self.request={};self.rebuild()
        if autostart:self.poll.start();QTimer.singleShot(0,self.refresh)
    @Property(QObject,constant=True)
    def filesSource(self):return self.transfers
    @Slot(str,result=str)
    def linkedName(self,key):return str(self.links.get(key,{}).get('name',''))
    @Slot(str,str,result=bool)
    def linkFile(self,key,file_key):
        if not self.transfers or not any(r['key']==key for r in normalized(self.raw,self.zone)):return False
        try:
            ref=self.transfers.event_reference(file_key) if file_key else None
            updated=dict(self.links)
            if ref:updated[key]=ref
            else:updated.pop(key,None)
            import tempfile
            self.links_path.parent.mkdir(parents=True,exist_ok=True)
            with tempfile.NamedTemporaryFile(mode='w',dir=self.links_path.parent,delete=False) as f:
                temp=Path(f.name);json.dump(updated,f);f.flush();os.fsync(f.fileno())
            try:os.replace(temp,self.links_path)
            finally:temp.unlink(missing_ok=True)
            self.links=updated;self._message='';self.changed.emit();return True
        except (OSError,ValueError) as e:
            self._message=str(e) if isinstance(e,ValueError) else 'Não foi possível salvar o vínculo.'
            self.changed.emit();return False
    @Slot(str)
    def activateEvent(self,key):
        if key not in self.links:self.showEvent(key);return
        if not self.transfers:return
        try:self.fileRequested.emit(self.transfers.open_event_reference(self.links[key]))
        except (ValueError,KeyError,TypeError):
            self._message='O arquivo vinculado mudou ou está indisponível. Escolha-o novamente pelo botão direito.';self.changed.emit()

    def first(self):return self._date-timedelta(days=self._date.weekday())
    def rebuild(self):
        self._days=layout(self.raw,(self.first() if self._mode=='week' else self._date).isoformat(),7 if self._mode=='week' else 1,self.zone,self._query)
        self.changed.emit();self.clockChanged.emit()
    @Property('QVariantList',notify=changed)
    def days(self):return self._days
    @Property('QVariantList',notify=clockChanged)
    def items(self):
        # Retain compact activity compatibility; the agenda grid keeps past events.
        now=time.time();return [dict(r,active=r['start']<=now<r['end'],seconds=int(now-r['start'] if r['start']<=now else r['start']-now),status='Em andamento' if r['start']<=now else 'Próximo evento',overlapCount=0) for r in normalized(self._activity_raw,self.zone) if r['end']>now]
    @Property('QVariantMap',notify=clockChanged)
    def selected(self):return next((r for r in self.items if r['key']==self._selected),next(iter(self.items),{}))
    @Slot(str)
    def selectEvent(self,key):self._selected=key;self.clockChanged.emit()
    @Property(str,notify=changed)
    def mode(self):return self._mode
    @Property(str,notify=changed)
    def selectedDate(self):return self._date.isoformat()
    @Property(str,notify=changed)
    def title(self):return f'{self._date.day} de {MONTHS[self._date.month-1]} de {self._date.year}' if self._mode=='day' else f'{self.first().strftime("%d/%m")} – {(self.first()+timedelta(days=6)).strftime("%d/%m/%Y")}'
    @Property(str,notify=changed)
    def subtitle(self):return WEEKDAYS[self._date.weekday()] if self._mode=='day' else ''
    @Property(str,notify=changed)
    def page(self):return self._page
    @Property(bool,notify=changed)
    def busy(self):return self._busy
    @Property(bool,notify=changed)
    def canReview(self):return self._writable and not self._uncertain and not self._busy
    @Property(bool,notify=changed)
    def writable(self):return self._writable
    @Property(str,notify=changed)
    def status(self):return self._message or self.data.get('status','')
    @Property(bool,notify=changed)
    def stale(self):return bool(self.data.get('stale',True))
    @Property('QVariantMap',notify=changed)
    def detail(self):return self._detail
    @Property('QVariantMap',notify=changed)
    def draft(self):return self._draft
    @Property('QVariantMap',notify=changed)
    def review(self):return self._review
    @Property(str,notify=changed)
    def scope(self):return self._scope
    @Property(float,notify=clockChanged)
    def nowMinute(self):
        n=datetime.now(calendar_zone(self.zone));return n.hour*60+n.minute
    @Property('QVariantList',notify=changed)
    def monthDays(self):
        first=self._month-timedelta(days=self._month.weekday());today=datetime.now(calendar_zone(self.zone)).date()
        return [dict(date=(d:=first+timedelta(days=i)).isoformat(),day=d.day,current=d.month==self._month.month,today=d==today,selected=d==self._date) for i in range(42)]
    @Property(str,notify=changed)
    def monthTitle(self):return MONTHS[self._month.month-1].capitalize()+' '+str(self._month.year)
    @Slot(int)
    def moveMonth(self,n):
        idx=self._month.year*12+self._month.month-1+n;self._month=date(idx//12,idx%12+1,1);self.changed.emit()
    @Slot(str)
    def setMode(self,value):
        if value in ('day','week') and self._page=='grid':self._mode=value;self.rebuild()
    @Slot(str)
    def chooseDate(self,value):
        if self._busy or self._page!='grid':return
        try:self._date=date.fromisoformat(value)
        except ValueError:return
        self.rebuild();self.refresh()
    @Slot(int)
    def navigate(self,n):self.chooseDate((self._date+timedelta(days=n*(7 if self._mode=='week' else 1))).isoformat())
    @Slot()
    def today(self):self.chooseDate(datetime.now(calendar_zone(self.zone)).date().isoformat())
    @Slot(str)
    def search(self,text):self._query=text[:200];self.rebuild()
    def send(self,request):
        # This Windows candidate has no approved calendar write/sync transport.
        return False
    @Slot()
    def refresh(self):
        if self._page!='grid':
            return
        self.data=read_cache(self.path,self.first().isoformat(),zone=self.zone)
        self.data['status'] = 'Cache local de leitura · ' + self.data.get('status','')
        self.raw=adapt_cache(self.data.get('items',[]))
        self._activity_raw=list(self.raw)
        self._writable=False
        self.rebuild()
    @Slot(bool)
    def gesture(self,active):self._gesture=active
    def background_refresh(self):
        if self._page=='grid' and not self._gesture:self.refresh()
    @Slot(str)
    def showEvent(self,key):
        if self._busy:return
        row=next((r for r in normalized(self.raw,self.zone) if r['key']==key),None)
        if not row:return
        raw=next((r for r in self.raw if r.get('id')==key),None)
        self._detail=row;self._selected=key;self._scope='event';self._page='detail';self._writable=False
        self._draft=form(raw,self.zone,self.selectedDate)
        self.changed.emit()
    @Slot()
    def newEvent(self):
        if self._busy or not self._writable:return
        self._original={};self._draft=form({},self.zone,self.selectedDate);self._page='edit';self._scope='event';self._uncertain=False;self.changed.emit()
    @Slot(bool)
    def editEvent(self,series=False):
        if self._busy or not self._writable:return
        self._scope='series' if series else 'event';self._uncertain=False
        if series and self._original.get('recurringEventId'):
            self.send(dict(op='event',id=self._original['id'],series=True,edit=True));return
        self._draft=form(self._original,self.zone,self.selectedDate);self._page='edit';self.changed.emit()
    @Slot(str,'QVariant')
    def setField(self,key,value):
        if hasattr(value,'toVariant'):value=value.toVariant()
        if self._page=='edit' and not self._busy and key in self._draft:
            self._draft=dict(self._draft,**{key:value});self.changed.emit()
    @Slot(str,int,int)
    def moveBlock(self,key,minutes,resize):
        if self._busy or not self._writable:return
        row=next((r for r in normalized(self.raw,self.zone) if r['key']==key),None)
        if not row:return
        self._pendingMove=(minutes,resize);self._detail=row;self._selected=key;self._scope='event';self._page='detail'
        self.send(dict(op='event',id=key,move=True))
    @Slot(bool)
    def prepare(self,delete=False):
        if self._busy or not self._writable or self._uncertain:return
        action='calendar_delete' if delete else 'calendar_update' if self._original else 'calendar_create'
        self.send(dict(op='prepare',action=action,original=self._original,values=self._draft,scope=self._scope))
    @Slot()
    def confirm(self):
        if self._page!='confirm' or self._busy or not self._review:return
        review=dict(self._review);self._review={};self._uncertain=True
        self.send(dict(op='commit',review=review))
    @Slot(result=bool)
    def back(self):
        if self._busy:return True
        if self._page=='grid':return False
        if self._page=='edit':self._page='discard' if self._draft!=form(self._original,self.zone,self.selectedDate) else ('detail' if self._original else 'grid')
        elif self._page=='confirm':self._page='edit';self._review={}
        elif self._page=='discard':self._page='edit'
        else:self._page='grid';self._message=''
        self.changed.emit();return True
    @Slot()
    def discard(self):
        if self._busy:return
        self._draft={};self._review={};self._page='grid';self._message='';self.changed.emit();self.refresh()
    @Slot(bool)
    def openSelected(self,meeting=False):
        url=self._detail.get('meetingUrl' if meeting else 'url','');parsed=urlparse(url)
        if parsed.scheme=='https' and parsed.hostname and not parsed.username:QDesktopServices.openUrl(QUrl(url))
    @Slot(str,bool)
    def openEvent(self,key,meeting):
        row=next((r for r in normalized(self.raw,self.zone) if r['key']==key),{})
        url=row.get('meetingUrl' if meeting else 'url','');parsed=urlparse(url)
        if parsed.scheme=='https' and parsed.hostname and not parsed.username:QDesktopServices.openUrl(QUrl(url))
    def received(self,code,status):
        self.deadline.stop();self._busy=False;request=self.request;op=request.get('op')
        try:
            raw=bytes(self.worker.readAllStandardOutput())
            if code or len(raw)>8_000_000:raise ValueError('A consulta não terminou. Tente atualizar.')
            result=json.loads(raw)
            if not result.get('ok'):raise ValueError(result.get('error','Falha na agenda'))
            data=result['result']
            if op=='range':
                self.raw=data['items']
                current=datetime.now(calendar_zone(self.zone)).date()
                first=date.fromisoformat(request['first'])
                if first<=current<first+timedelta(days=7):
                    local=read_cache(self.path)
                    merged={r['id']:r for r in adapt_cache(local.get('items',[]))}
                    start=datetime.combine(first,datetime.min.time(),calendar_zone(self.zone)).timestamp();end=datetime.combine(first+timedelta(days=7),datetime.min.time(),calendar_zone(self.zone)).timestamp()
                    for row in normalized(list(merged.values()),self.zone):
                        if row['start']<end and row['end']>start:merged.pop(row['key'],None)
                    merged.update({r['id']:r for r in self.raw if r.get('id')});self._activity_raw=list(merged.values())
                self._writable=data['writable'];self.data=dict(stale=data['stale'],status=data.get('warning','Última agenda salva · atualização pendente') if data['stale'] else '');self.rebuild()
            elif op=='event':
                self._original=data['event'];self._writable=data['writable'];self._uncertain=False
                self._detail=next(iter(normalized([self._original],self.zone)),{})
                self._draft=form(self._original,self.zone,self.selectedDate)
                if request.get('edit') or request.get('move'):self._page='edit'
                if request.get('move'):
                    minutes,resize=self._pendingMove
                    start=datetime.fromisoformat(self._draft['startDate']+'T'+self._draft['startTime']);end=datetime.fromisoformat(self._draft['endDate']+'T'+self._draft['endTime'])
                    if not resize:start+=timedelta(minutes=minutes)
                    end+=timedelta(minutes=minutes)
                    self._draft.update(startDate=start.date().isoformat(),startTime=start.strftime('%H:%M'),endDate=end.date().isoformat(),endTime=end.strftime('%H:%M'))
            elif op=='prepare':self._review=data;self._page='confirm'
            elif op=='commit':
                self._page='grid';self._original={};self._draft={};self._uncertain=False;self.changed.emit();self.refresh();return
        except (ValueError,TypeError,KeyError) as e:
            self._message=str(e)
            if op=='range':self.data.update(stale=True);self._writable=False
            if op=='commit':self._page='edit';self._message='Resultado não confirmado. Não reenviamos a alteração. Reabra o evento para verificar. '+str(e)
        self.changed.emit()
    @property
    def pending(self):return self._busy or self._page in ('edit','confirm','discard')
    def close(self):
        self.poll.stop();self.clock.stop();self.deadline.stop()
        if self.worker.state()!=QProcess.NotRunning:self.worker.kill();self.worker.waitForFinished(1600)
