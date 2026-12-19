import http.client,json,math,re,secrets,time,unicodedata
from urllib.parse import urlencode

def norm(value):
    value=unicodedata.normalize('NFKD',str(value)).casefold()
    return ' '.join(re.sub(r'[^\w]+',' ',''.join(c for c in value if not unicodedata.combining(c))).split())

def signature(media):
    duration=media.get('duration',0)
    if not isinstance(duration,(int,float)) or not math.isfinite(duration) or not 1<=duration<=3600:return None
    title=str(media.get('title','')).strip()[:240];artist=str(media.get('artist','')).strip()[:240]
    if not title or not artist:return None
    return {'track_name':title,'artist_name':artist,'album_name':str(media.get('album',''))[:240],'duration':round(duration,3)}

def matches(record,query):
    if not isinstance(record,dict) or norm(record.get('trackName',''))!=norm(query['track_name']):return False
    # Match complete artist names, allowing a collaborator list, never substrings.
    artists=re.split(r',|;| feat\.? | featuring | & | e ',str(record.get('artistName','')),flags=re.I)
    artists={norm(a) for a in artists if a.strip()}
    requested={norm(a) for a in re.split(r',|;',query['artist_name']) if a.strip()}
    if not requested.issubset(artists):return False
    duration=record.get('duration')
    tolerance=5 if query.get('album_name') and norm(record.get('albumName',''))==norm(query['album_name']) else 2
    return type(duration) in (float,int) and math.isfinite(duration) and abs(duration-query['duration'])<=tolerance

def parse_lrc(text,duration):
    if not isinstance(text,str) or len(text.encode())>60000:return []
    lines=[];offset=0
    offset_match=re.search(r'\[offset:([+-]?\d+)\]',text,re.I)
    if offset_match:offset=max(-10000,min(10000,int(offset_match[1])))/1000
    for raw in text.splitlines():
        stamps=re.findall(r'\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?\]',raw)
        if not stamps:continue
        words=re.sub(r'\[\d{1,3}:[0-5]\d(?:[.:]\d{1,3})?\]','',raw).strip()
        if len(words)>400:return []
        for minute,second,fraction in stamps:
            at=max(0,int(minute)*60+int(second)+(int(fraction)/(10**len(fraction)) if fraction else 0)+offset)
            if at<=duration+2:lines.append({'at':round(at,3),'text':words})
    lines.sort(key=lambda line:line['at'])
    # Two lines at one timestamp belong together; preserve all original text.
    merged=[]
    for line in lines:
        if merged and merged[-1]['at']==line['at']:
            if line['text'] and line['text']!=merged[-1]['text']:merged[-1]['text']+='\n'+line['text']
        else:merged.append(line)
    if len(merged)>500 or len(json.dumps(merged,ensure_ascii=False).encode())>48000:return []
    return merged if any(line['text'] for line in merged) else []

class RateLimited(Exception):
    def __init__(self,delay):self.delay=delay

def fetch(path,query):
    conn=http.client.HTTPSConnection('lrclib.net',timeout=5)
    try:
        conn.request('GET',path+'?'+urlencode(query),headers={'Accept':'application/json','User-Agent':'Luma/1.0 (http://127.0.0.1:18744/; personal local media display)'})
        response=conn.getresponse()
        if response.status==404:return None
        if response.status==429:
            retry=response.getheader('Retry-After','60')
            delay=max(1,int(retry)) if retry.isdigit() else 60
            raise RateLimited(delay+secrets.randbelow(max(2,int(delay*.2))))
        if response.status!=200:raise OSError('Lyrics provider unavailable')
        payload=response.read(2_000_001)
        if len(payload)>2_000_000:raise ValueError('Lyrics response too large')
        return json.loads(payload)
    finally:conn.close()

def lookup(query):
    record=fetch('/api/get',query)
    if not matches(record,query):record=None
    # An exact album result can contain only plain text while the same recording
    # has timed lyrics in another valid catalog entry. Never stop at that result.
    if record is None or (not record.get('instrumental') and not parse_lrc(record.get('syncedLyrics'),query['duration'])):
        time.sleep(.3)
        try:
            candidates=fetch('/api/search',{'track_name':query['track_name'],'artist_name':query['artist_name']})
        except (OSError,ValueError):
            if record is None:raise
            candidates=[]
        candidates=[r for r in candidates[:50] if matches(r,query)] if isinstance(candidates,list) else []
        if record is not None:candidates.append(record)
        candidates.sort(key=lambda r:(not bool(parse_lrc(r.get('syncedLyrics'),query['duration'])),norm(r.get('albumName',''))!=norm(query['album_name']),abs(r['duration']-query['duration'])))
        record=candidates[0] if candidates else None
    if not record:return {'state':'missing','message':'Ainda n├úo encontramos uma letra para esta grava├º├úo.'}
    ident=record.get('id');ident=ident if type(ident)is int and ident>0 else 0
    base={'source':'LRCLIB','sourceUrl':'https://lrclib.net/api/get/'+str(ident) if ident else 'https://lrclib.net/','recordId':ident}
    if record.get('instrumental') is True:return dict(base,state='instrumental',message='Faixa instrumental no cat├ílogo LRCLIB.')
    lines=parse_lrc(record.get('syncedLyrics'),query['duration'])
    if lines:return dict(base,state='synced',message='Letra sincronizada ┬À LRCLIB',lines=lines)
    plain=record.get('plainLyrics')
    if isinstance(plain,str) and plain.strip() and len(plain.encode())<=30000:
        return dict(base,state='plain',message='Letra dispon├¡vel sem sincroniza├º├úo ┬À LRCLIB',plain=plain.strip())
    return dict(base,state='missing',message='Esta grava├º├úo ainda n├úo tem letra dispon├¡vel.')

