"""Local five-band model and offline DSP. No endpoint configuration or shared audio."""
import math
import hashlib
import json
import os
from pathlib import Path
from tempfile import NamedTemporaryFile
from .equalizer_presets import DEFAULT_BANDS, PRESETS, JBL_PRESETS

def builtin(name):
    if name in JBL_PRESETS:
        preamp,bands=JBL_PRESETS[name]
    else:
        preamp,gains=PRESETS[name]
        bands=[[f,q,g] for (f,q,_),g in zip(DEFAULT_BANDS,gains)]
    return validate(dict(preamp=preamp,bands=bands,bypass=name=='Original'))

def validate(cfg):
    def bounded(value, low, high):
        if type(value) not in (float,int) or not math.isfinite(value) or not low<=value<=high:
            raise ValueError('Parametro fora dos limites do equalizador.')
        return float(value)
    if not isinstance(cfg,dict) or type(cfg.get('bypass')) is not bool:
        raise ValueError('Perfil invalido.')
    items=cfg.get('bands')
    if not isinstance(items,(list,tuple)) or len(items)!=5 or not all(isinstance(r,(tuple,list)) and len(r)==3 for r in items):
        raise ValueError('Sao exigidas cinco bandas completas.')
    return dict(preamp=bounded(cfg.get('preamp'),-24,0),bypass=cfg['bypass'],
                bands=[[bounded(f,20,20000),bounded(q,.3,8),bounded(g,-12,9)] for f,q,g in items])

class Profiles:
    def __init__(self, path):
        self.path=Path(path)
        try:
            self.data=json.loads(self.path.read_text(encoding='utf-8'))
            if not isinstance(self.data,dict): self.data={}
        except (OSError,ValueError):
            self.data={}
    @staticmethod
    def key(endpoint):
        return hashlib.sha256(endpoint.encode()).hexdigest()
    def load(self,endpoint):
        try:
            cfg=self.data[self.key(endpoint)]
            return cfg['preset'],validate(cfg['config'])
        except (KeyError,TypeError,ValueError):
            return 'Original',builtin('Original')
    def save(self,endpoint,preset,cfg):
        updated={**self.data,self.key(endpoint):dict(preset=preset,config=validate(cfg))}
        self.path.parent.mkdir(parents=True,exist_ok=True)
        tmp=None
        try:
            with NamedTemporaryFile(mode='w',encoding='utf-8',delete=False,dir=self.path.parent) as f:
                tmp=Path(f.name)
                json.dump(updated,f,ensure_ascii=False,allow_nan=False)
                f.flush()
                os.fsync(f.fileno())
            os.replace(tmp,self.path)
            self.data=updated
        finally:
            if tmp:tmp.unlink(missing_ok=True)

def coefficients(index, frequency, q, gain, rate):
    # RBJ-style low shelf, three peaks, high shelf; Q retained from the Linux curves.
    if not gain:
        return 1.,0.,0.,0.,0.
    if rate<44100:
        raise ValueError('Esta previa exige amostragem de pelo menos 44,1 kHz.')
    theta=2*math.pi*frequency/rate
    sn,cs=math.sin(theta),math.cos(theta)
    a=10**(gain/40)
    alpha=sn/(2*q)
    if 0<index<4:
        b0,b1,b2=1+alpha*a,-2*cs,1-alpha*a
        a0,a1,a2=1+alpha/a,-2*cs,1-alpha/a
    else:
        h=2*math.sqrt(a)*alpha
        p,m=a+1,a-1
        if index==0:
            b0,b1,b2=a*(p-m*cs+h),2*a*(m-p*cs),a*(p-m*cs-h)
            a0,a1,a2=p+m*cs+h,-2*(m+p*cs),p+m*cs-h
        else:
            b0,b1,b2=a*(p+m*cs+h),-2*a*(m+p*cs),a*(p+m*cs-h)
            a0,a1,a2=p-m*cs+h,2*(m-p*cs),p-m*cs-h
    return b0/a0,b1/a0,b2/a0,a1/a0,a2/a0

def render_owned_samples(samples, cfg, rate=48000):
    cfg=validate(cfg)
    if len(samples)>rate*4:
        raise ValueError('Limite da bancada: quatro segundos de sinal proprio.')
    if cfg['bypass']:
        return list(samples)
    gain=10**(cfg['preamp']/20)
    out=[x*gain for x in samples]
    for i,band in enumerate(cfg['bands']):
        b0,b1,b2,a1,a2=coefficients(i,*band,rate)
        s1=s2=0.
        for j,x in enumerate(out):
            y=b0*x+s1
            s1=b1*x-a1*y+s2
            s2=b2*x-a2*y
            out[j]=y
    return out
