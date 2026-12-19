"""Windows calendar range/cache. Deliberately has no URL, OAuth, or network client."""
from contextlib import closing
from datetime import date, datetime, time as wall_time, timedelta
from pathlib import Path
from urllib.parse import urlparse
import json, sqlite3, stat, time
from .agenda_model import calendar_zone, stamp

CADENCE=300
MAX_AGE=7200
CAP=2500
PAGES=50

class AgendaReadError(Exception):
    pass
class AgendaAuthExpired(AgendaReadError):
    pass

def window(first,zone='America/Sao_Paulo'):
    day=date.fromisoformat(first)
    tz=calendar_zone(zone)
    start=datetime.combine(day,wall_time(),tz)
    return start,datetime.combine(day+timedelta(days=7),wall_time(),tz)

def valid_link(value,hosts):
    if not isinstance(value,str) or len(value)>2000:return ''
    try:
        parsed=urlparse(value)
        return value if parsed.scheme=='https' and parsed.hostname in hosts and not parsed.username else ''
    except ValueError:
        return ''

def normalize(item,zone):
    if not isinstance(item,dict):
        return None
    key=item.get('id')
    if not isinstance(key,str) or not key or len(key)>1024 or item.get('status')=='cancelled':
        return None
    start,end=item.get('start'),item.get('end')
    if not isinstance(start,dict) or not isinstance(end,dict):
        return None
    all_day='date' in start
    field='date' if all_day else 'dateTime'
    if not isinstance(start.get(field),str) or not isinstance(end.get(field),str):
        return None
    try:
        if stamp(end,zone)<=stamp(start,zone):return None
    except (TypeError,ValueError,OverflowError):return None
    title=item.get('summary')
    title=' '.join(title.split())[:200] if isinstance(title,str) else ''
    entry=item.get('conferenceData')
    points=entry.get('entryPoints',[]) if isinstance(entry,dict) else []
    meeting=item.get('hangoutLink')
    if not meeting and isinstance(points,list):
        meeting=next((p.get('uri') for p in points if isinstance(p,dict) and p.get('entryPointType')=='video'),'')
    return dict(source_id='calendar:primary:'+key,title=title,date=start[field],end=end[field],
                all_day=all_day,url=valid_link(item.get('htmlLink'),{'calendar.google.com','www.google.com'}),
                meeting_url=valid_link(meeting,{'meet.google.com'}))
                
def read_range(read_page,first,zone='America/Sao_Paulo'):
    """read_page(params) must be a separately authorized primary-calendar read."""
    if not callable(read_page):
        raise AgendaAuthExpired('Conexao nao configurada.')
    start,end=window(first,zone)
    params=dict(calendar_id='primary',time_min=start.isoformat(),time_max=end.isoformat(),
                single_events=True,order_by='startTime',show_deleted=False)
    items={};tokens=set()
    for _ in range(PAGES):
        page=read_page(dict(params))
        if not isinstance(page,dict) or not isinstance(page.get('items'),list):
            raise AgendaReadError('Resposta de pagina invalida.')
        for item in page['items']:
            row=normalize(item,zone)
            if row is None or row['source_id'] in items:
                continue
            items[row['source_id']]=row
            if len(items)>CAP:
                raise AgendaReadError('Agenda incompleta: limite excedido.')
        token=page.get('nextPageToken')
        if token is None or token=='':
            return dict(items=list(items.values()),window_start=start.isoformat(),window_end=end.isoformat(),
                        calendar_version=2,truncated=False)
        if not isinstance(token,str) or len(token)>2048 or token in tokens:
            raise AgendaReadError('Agenda incompleta: paginacao invalida.')
        tokens.add(token)
        params['page_token']=token
    raise AgendaReadError('Agenda incompleta: limite de paginas excedido.')

def service_name(first,zone='America/Sao_Paulo'):
    calendar_zone(zone)
    return 'calendar:'+date.fromisoformat(first).isoformat()+':'+zone

class WeeklyCache:
    def __init__(self,path):
        self.path=Path(path)
    def _open(self):
        for path in (self.path,*self.path.parents):
            try:info=path.lstat()
            except FileNotFoundError:continue
            if path.is_symlink() or getattr(info,'st_file_attributes',0)&stat.FILE_ATTRIBUTE_REPARSE_POINT:
                raise AgendaReadError('Cache nao pode usar caminhos redirecionados.')
        self.path.parent.mkdir(parents=True,exist_ok=True)
        db=sqlite3.connect(self.path,timeout=1)
        try:
            with db:
                db.execute('CREATE TABLE IF NOT EXISTS sources (service TEXT PRIMARY KEY, success REAL, attempt REAL, error TEXT, payload TEXT)')
                columns={r[1] for r in db.execute('PRAGMA table_info(sources)')}
                if 'attempt' not in columns:
                    db.execute('ALTER TABLE sources ADD COLUMN attempt REAL')
            return db
        except BaseException:
            db.close()
            raise

    def sync(self,read_page, first, *, zone='America/Sao_Paulo',now=None,force=False):
        if not callable(read_page):
            return 'connection_required'
        now=time.time() if now is None else now
        key=service_name(first,zone)
        # Attempt time is claimed before any provider call. No double refresh or replay.
        with closing(self._open()) as db, db:
            db.execute('BEGIN IMMEDIATE')
            row=db.execute('SELECT attempt FROM sources WHERE service=?',(key,)).fetchone()
            if row and row[0] is not None and now-row[0]<(30 if force else CADENCE):
                return 'not_due'
            db.execute("""INSERT INTO sources(service,success,attempt,error,payload)
                          VALUES (?,NULL,?,'',?) ON CONFLICT(service) DO UPDATE SET attempt=excluded.attempt""",
                       (key,now,'{"items":[]}'))
        try:
            payload=read_range(read_page,first,zone)
            error=''
        except AgendaAuthExpired:
            payload,error=None,'reauthorization_required'
        except (AgendaReadError,OSError,ValueError,TimeoutError):
            payload,error=None,'range_failed'
        with closing(self._open()) as db, db:
            if payload is None:
                result=db.execute('UPDATE sources SET error=? WHERE service=? AND attempt=?',(error,key,now))
            else:
                result=db.execute('UPDATE sources SET success=?,error=?,payload=? WHERE service=? AND attempt=?',
                    (now,'',json.dumps(payload,allow_nan=False,ensure_ascii=False),key,now))
        if not result.rowcount:return 'superseded'
        return error or 'connected'

    def read(self,first,now=None,zone='America/Sao_Paulo'):
        from .island_agenda import read_cache
        return read_cache(self.path,first,now,zone)
