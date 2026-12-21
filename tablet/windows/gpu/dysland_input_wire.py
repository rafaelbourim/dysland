"""Bounded, versioned Dysland Tablet input records. No I/O side effects on import."""
import hmac,json,re,time

MAX_LINE=4096
MOVEMENT_LIMIT=512
WHEEL_LIMIT=960
KEYS=frozenset(('backspace','enter','tab','escape','delete','left','right','up','down','home','end','space'))
KINDS=frozenset(('move','click','scroll','text','key','ping','bye'))

class ProtocolError(ValueError):
    pass
def exact_int(value,edge):
    if type(value) is not int or not -edge<=value<=edge:
        raise ProtocolError('invalid integer')
    return value
def read_object(raw):
    if not isinstance(raw,bytes) or not raw or len(raw)>MAX_LINE:
        raise ProtocolError('invalid record size')
    def pairs(items):
        result={}
        for k,v in items:
            if k in result:raise ProtocolError('duplicate field')
            result[k]=v
        return result
    try: value=json.loads(raw.decode('utf-8'),object_pairs_hook=pairs)
    except (ValueError,UnicodeError,RecursionError) as exc:raise ProtocolError('invalid JSON') from exc
    if type(value) is not dict:raise ProtocolError('object required')
    return value
class Offer:
    def __init__(self,identity,token,ttl=90,clock=time.monotonic):
        if not re.fullmatch(r'[0-9a-f]{32}',identity) or not re.fullmatch(r'[0-9a-f]{64}',token):
            raise ProtocolError('invalid offer')
        self.identity,self._token,self._clock,self._used=identity,token,clock,False
        self.deadline=clock()+ttl
    def authenticate(self,raw):
        if self._used or self._clock()>=self.deadline:return False
        value=read_object(raw)
        token=value.get('token')
        if set(value)!={'type','v','token','id'} or value.get('type')!='auth' or type(value.get('v')) is not int or value['v']!=1 or value.get('id')!=self.identity or type(token) is not str or not re.fullmatch(r'[0-9a-f]{64}',token):
            return False
        if not hmac.compare_digest(token,self._token):return False
        self._used=True
        self._token=None
        return True
    def expired(self):
        return self._clock()>=self.deadline
def event(raw):
    d=read_object(raw)
    kind=d.get('type')
    if type(kind) is not str or kind not in KINDS:raise ProtocolError('unknown event')
    def fields(*args):
        if set(d)!=set(('type',*args)):raise ProtocolError('unexpected field')
    if kind=='move':
        fields('dx','dy')
        return kind,exact_int(d['dx'],MOVEMENT_LIMIT),exact_int(d['dy'],MOVEMENT_LIMIT)
    if kind=='scroll':
        fields('dy')
        return kind,exact_int(d['dy'],WHEEL_LIMIT)
    if kind=='click':
        fields('button','count')
        button=d['button'];count=d['count']
        if button not in ('left','right') or type(count) is not int or count not in (1,2):
            raise ProtocolError('invalid click')
        return kind,button,count
    if kind=='text':
        fields('text')
        s=d['text']
        if type(s) is not str or not s or len(s)>64 or any(ord(ch)<32 or 127<=ord(ch)<160 or 0xD800<=ord(ch)<=0xDFFF for ch in s):
            raise ProtocolError('invalid text')
        if len(s.encode('utf-16-le'))>128:raise ProtocolError('text too long')
        return kind,s
    if kind=='key':
        fields('key')
        if type(d['key']) is not str or d['key'] not in KEYS:raise ProtocolError('invalid key')
        return kind,d['key']
    fields()
    return (kind,)
class Limiter:
    """Small burst budget with a hard cap, no queue or replay."""
    def __init__(self,clock=time.monotonic,rate=110,capacity=32):
        self.clock,self.rate,self.capacity=clock,rate,capacity
        self.last,self.credit=clock(),capacity
    def allow(self,weight=1):
        t=self.clock()
        self.credit=min(self.capacity,self.credit+max(0,t-self.last)*self.rate)
        self.last=t
        if self.credit<weight:return False
        self.credit-=weight
        return True
class Framer:
    """Bound pending data across short reads; partial records survive timeouts."""
    def __init__(self,channel):
        self.channel=channel
        self.buf=bytearray()
    def next(self):
        while True:
            at=self.buf.find(b'\n')
            if at>=0:
                if not 0<at<=MAX_LINE:raise ProtocolError('invalid line')
                line=bytes(self.buf[:at])
                del self.buf[:at+1]
                return line
            if len(self.buf)>MAX_LINE:raise ProtocolError('oversized line')
            data=self.channel.recv(min(2048,MAX_LINE+1-len(self.buf)))
            if not data:raise EOFError
            self.buf.extend(data)
