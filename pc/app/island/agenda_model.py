"""Calendar geometry and explicit edits. No network, no credential access."""
from datetime import datetime,date,time,timedelta,timezone
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError
from pathlib import Path
import re

WEEKDAYS=['Seg','Ter','Qua','Qui','Sex','Sáb','Dom']
MONTHS=['janeiro','fevereiro','março','abril','maio','junho','julho','agosto','setembro','outubro','novembro','dezembro']
def calendar_zone(zone):
    try:
        return ZoneInfo(zone)
    except ZoneInfoNotFoundError:
        # Preserved Windows profile, modern Sao Paulo dates only when tzdata is absent.
        if zone in ('UTC','Etc/UTC'):
            return timezone.utc
        if zone=='America/Sao_Paulo':
            return timezone(timedelta(hours=-3), 'BRT')
        raise

def system_zone():
    try:return str(Path('/etc/localtime').resolve()).split('/zoneinfo/',1)[1]
    except (IndexError,OSError):return 'America/Sao_Paulo'
def stamp(field,zone):
    if 'date' in field:return datetime.combine(date.fromisoformat(field['date']),time(),calendar_zone(zone))
    dt=datetime.fromisoformat(field['dateTime'].replace('Z','+00:00'))
    if dt.tzinfo is None:raise ValueError('Horário sem fuso')
    return dt.astimezone(calendar_zone(zone))
def adapt_cache(items):
    adapted=[]
    for row in items:
        if not isinstance(row,dict) or not all(isinstance(row.get(key),str)
                for key in ('source_id','date','end')) or not row['source_id']:
            continue
        key='date' if row.get('all_day') else 'dateTime'
        adapted.append(dict(id=row['source_id'].removeprefix('calendar:primary:'),
            summary=row.get('title',''),start={key:row['date']},end={key:row['end']},
            htmlLink=row.get('url',''),hangoutLink=row.get('meeting_url','')))
    return adapted

def normalized(raw,zone):
    result=[];seen=set()
    for e in raw:
        try:
            key=e['id'];start=stamp(e['start'],zone);end=stamp(e['end'],zone)
            if key in seen or e.get('status')=='cancelled' or end<=start:continue
            seen.add(key)
            link=e.get('hangoutLink') or next((x.get('uri','') for x in e.get('conferenceData',{}).get('entryPoints',[]) if x.get('entryPointType')=='video'),'')
            result.append(dict(key=key,title=e.get('summary') or 'Sem título',start=start.timestamp(),end=end.timestamp(),allDay='date' in e['start'],location=e.get('location',''),description=e.get('description',''),url=e.get('htmlLink',''),meetingUrl=link,recurring=bool(e.get('recurringEventId') or e.get('recurrence')),etag=e.get('etag','')))
        except (KeyError,TypeError,ValueError,OverflowError):continue
    return sorted(result,key=lambda r:(r['start'],r['key']))
def layout(raw,first,count,zone,query=''):
    rows=normalized(raw,zone);days=[];query=query.casefold().strip();today=datetime.now(calendar_zone(zone)).date()
    for n in range(count):
        d=date.fromisoformat(first)+timedelta(days=n);start=datetime.combine(d,time(),calendar_zone(zone));end=datetime.combine(d+timedelta(days=1),time(),calendar_zone(zone))
        selected=[dict(r) for r in rows if r['start']<end.timestamp() and r['end']>start.timestamp() and (not query or query in (' '.join(str(r[k]) for k in ('title','description','location'))).casefold())]
        timed=[];all_day=[]
        for r in selected:
            if r['allDay']:all_day.append(r);continue
            a=datetime.fromtimestamp(max(r['start'],start.timestamp()),calendar_zone(zone));b=datetime.fromtimestamp(min(r['end'],end.timestamp()),calendar_zone(zone))
            r.update(day=d.isoformat(),fromMinute=a.hour*60+a.minute,toMinute=1440 if b.date()>d else b.hour*60+b.minute,timeLabel=a.strftime('%H:%M')+' – '+('24:00' if b.date()>d else b.strftime('%H:%M')),continuesBefore=r['start']<start.timestamp(),continuesAfter=r['end']>end.timestamp())
            timed.append(r)
        # Allocate connected overlap groups; equal-width lanes stable by event identity.
        groups=[];group=[];until=-1
        for r in timed:
            if group and r['fromMinute']>=until:groups.append(group);group=[];until=-1
            group.append(r);until=max(until,r['toMinute'])
        if group:groups.append(group)
        for group in groups:
            ends=[]
            for r in group:
                lane=next((i for i,e in enumerate(ends) if e<=r['fromMinute']),len(ends))
                if lane==len(ends):ends.append(r['toMinute'])
                else:ends[lane]=r['toMinute']
                r['lane']=lane
            for r in group:r['lanes']=len(ends)
        days.append(dict(date=d.isoformat(),day=d.day,weekday=WEEKDAYS[d.weekday()],today=d==today,events=timed,allDay=all_day))
    return days

def form(event,zone,selected):
    start=stamp(event['start'],zone) if event else datetime.combine(date.fromisoformat(selected),time(9),calendar_zone(zone))
    end=stamp(event['end'],zone) if event else start+timedelta(hours=1)
    all_day=bool(event and 'date' in event['start'])
    values=dict(title=event.get('summary',''),startDate=start.date().isoformat(),startTime=start.strftime('%H:%M'),endDate=(end.date()-timedelta(days=1) if all_day else end.date()).isoformat(),endTime=end.strftime('%H:%M'),allDay=all_day,location=event.get('location',''),description=event.get('description',''),frequency='KEEP' if event.get('recurrence') else 'NONE',until='',weekdays=[['MO','TU','WE','TH','FR','SA','SU'][start.weekday()]],interval=1,zone=zone)
    for rule in event.get('recurrence',[]):
        if not rule.startswith('RRULE:'):continue
        fields=dict(x.split('=',1) for x in rule[6:].split(';') if '=' in x)
        if fields.get('BYDAY') and all(x in ['MO','TU','WE','TH','FR','SA','SU'] for x in fields['BYDAY'].split(',')):values['weekdays']=fields['BYDAY'].split(',')
        if fields.get('INTERVAL','').isdigit():values['interval']=int(fields['INTERVAL'])
        until=fields.get('UNTIL','')
        if until:
            try:values['until']=(datetime.strptime(until,'%Y%m%dT%H%M%SZ').replace(tzinfo=timezone.utc).astimezone(calendar_zone(zone)).date() if until.endswith('Z') else datetime.strptime(until,'%Y%m%d').date()).isoformat()
            except ValueError:pass
    return values

def make_body(values,original=None):
    original=original or {};zone=values['zone'];tz=calendar_zone(zone)
    title=str(values['title']).strip()
    if not title:raise ValueError('Informe um título.')
    if len(title)>200 or len(values.get('description',''))>20000:raise ValueError('Texto muito longo.')
    d1=date.fromisoformat(values['startDate']);d2=date.fromisoformat(values['endDate'])
    if values.get('allDay'):
        if d2<d1:raise ValueError('A data final deve ser igual ou posterior à inicial.')
        a={'date':d1.isoformat()};b={'date':(d2+timedelta(days=1)).isoformat()}
    else:
        def local(d,t):
            naive=datetime.combine(d,time.fromisoformat(t));aware=naive.replace(tzinfo=tz)
            if aware.astimezone(timezone.utc).astimezone(tz).replace(tzinfo=None)!=naive:raise ValueError('Esse horário não existe no fuso escolhido.')
            if aware.utcoffset()!=aware.replace(fold=1).utcoffset():raise ValueError('Horário ambíguo na mudança de fuso; ajuste pelo Google Agenda.')
            return aware
        start=local(d1,values['startTime']);end=local(d2,values['endTime'])
        if end<=start:raise ValueError('O término deve ser posterior ao início.')
        start_zone=original.get('start',{}).get('timeZone',zone);end_zone=original.get('end',{}).get('timeZone',start_zone)
        a={'dateTime':start.astimezone(ZoneInfo(start_zone)).isoformat(),'timeZone':start_zone};b={'dateTime':end.astimezone(ZoneInfo(end_zone)).isoformat(),'timeZone':end_zone}
    body=dict(summary=title,start=a,end=b,location=str(values.get('location','')),description=str(values.get('description','')))
    freq=values.get('frequency','KEEP')
    if freq!='KEEP':
        if original.get('recurrence') and (len(original['recurrence'])!=1 or not re.fullmatch(r'RRULE:FREQ=(DAILY|WEEKLY|MONTHLY)(;(INTERVAL=[0-9]+|BYDAY=(MO|TU|WE|TH|FR|SA|SU)(,(MO|TU|WE|TH|FR|SA|SU))*|UNTIL=[0-9TZ]+|COUNT=[0-9]+))*',original['recurrence'][0])):
            raise ValueError('Esta série tem regras especiais. Mantenha a repetição ou altere-a no Google Agenda.')
        if freq not in ('NONE','DAILY','WEEKLY','MONTHLY'):raise ValueError('Repetição inválida.')
        if original.get('recurringEventId') and freq!='NONE':raise ValueError('Edite a série inteira para mudar a repetição.')
        recurrence=[]
        if freq!='NONE':
            rule='RRULE:FREQ='+freq
            if freq=='WEEKLY':
                allowed=['MO','TU','WE','TH','FR','SA','SU'];selected=values.get('weekdays',[])
                if not isinstance(selected,list) or not selected or any(x not in allowed for x in selected):raise ValueError('Escolha pelo menos um dia da semana.')
                interval=int(values.get('interval',1))
                if not 1<=interval<=52:raise ValueError('Use um intervalo entre 1 e 52 semanas.')
                rule+=';BYDAY='+','.join(x for x in allowed if x in selected)+';INTERVAL='+str(interval)
            if values.get('until'):
                last=date.fromisoformat(values['until'])
                if last<d1:raise ValueError('O fim da repetição antecede o evento.')
                suffix=last.strftime('%Y%m%d') if values.get('allDay') else datetime.combine(last,time(23,59,59),tz).astimezone(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
                rule+=';UNTIL='+suffix
            recurrence=[rule]
        if recurrence or original.get('recurrence'):body['recurrence']=recurrence
    # PATCH only fields actually edited; preserve event timezone for untouched times.
    if original:
        previous=form(original,zone,d1.isoformat())
        if all(values.get(k)==previous.get(k) for k in ('startDate','startTime','endDate','endTime','allDay')):
            body.pop('start');body.pop('end')
        body={k:v for k,v in body.items() if original.get(k, '')!=v}
    return body
