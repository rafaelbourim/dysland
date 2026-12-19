"""Bounded local vector layout for validated math. No TeX execution or network."""
from dataclasses import dataclass
from html import escape
from html.parser import HTMLParser
import base64, math
from functools import lru_cache

@dataclass
class Box:
    width:float
    above:float
    below:float
    svg:str

def move(box,x,y):
    return '<g transform="translate(%.3f %.3f)">%s</g>'%(x,y,box.svg)

def text_box(text,size=16):
    # Native Qt metrics match the font used in the SVG, when UI is running.
    from PySide6.QtGui import QGuiApplication,QFont,QFontMetricsF,QFontDatabase
    if QGuiApplication.instance():
        font=QFont(font_family());font.setPixelSize(round(size));m=QFontMetricsF(font)
        width=m.horizontalAdvance(text);a=m.ascent();b=m.descent()
    else:
        width=sum(.36 if c in ' .,;:il' else .68 for c in text)*size;a=.94*size;b=.25*size
    return Box(width,a,b,'<text x="0" y="0" font-size="%.3f" xml:space="preserve">%s</text>'%(size,escape(text)))

class Tree(HTMLParser):
    def __init__(self):super().__init__();self.root=['root',[]];self.stack=[self.root]
    def handle_starttag(self,tag,attrs):
        if tag not in ('span','sup','sub','b','i','mathbox','mathunderbrace','mathfrac','mathroot'):raise ValueError('Unsupported vector content')
        node=[tag,[]];self.stack[-1][1].append(node);self.stack.append(node)
    def handle_endtag(self,tag):
        if len(self.stack)<=1 or self.stack[-1][0]!=tag:raise ValueError('Unbalanced vector content')
        self.stack.pop()
    def handle_data(self,data):self.stack[-1][1].append(data)

def layout(node,size=16,depth=0):
    if depth>20:raise ValueError('Vector depth')
    if isinstance(node,str):return text_box(node,size)
    tag,children=node
    if tag=='mathunderbrace' and len(children)==2:
        expression,label=(layout(children[0],size,depth+1),layout(children[1],size*.75,depth+1))
        span=max(12.,expression.width)
        width=max(span,label.width)+4
        mid=width/2;left=mid-span/2;right=mid+span/2
        h=min(3.,span/6)
        y=expression.below+2
        brace=('<path d="M %.3f %.3f Q %.3f %.3f %.3f %.3f H %.3f '
               'Q %.3f %.3f %.3f %.3f Q %.3f %.3f %.3f %.3f H %.3f '
               'Q %.3f %.3f %.3f %.3f" fill="none" stroke="#f3f4f6" '
               'stroke-width="1" stroke-linecap="round"/>')%(
                   left,y,left,y+h,left+h,y+h,mid-h,mid,y+h,mid,y+2*h,
                   mid,y+h,mid+h,y+h,right-h,right,y+h,right,y)
        label_y=y+2*h+2+label.above
        return Box(width,expression.above,label_y+label.below,
            move(expression,mid-expression.width/2,0)+brace+move(label,mid-label.width/2,label_y))
    if tag=='mathroot' and len(children)==2:
        radicand=layout(children[0],size,depth+1)
        index=layout(children[1],size*.58,depth+1)
        x=max(size*.72,index.width+size*.43)
        top=-radicand.above-2;bottom=max(radicand.below-1,size*.15)
        width=x+radicand.width+2
        axis=top+(bottom-top)*.58
        pen=('<path d="M %.3f %.3f l %.3f %.3f L %.3f %.3f L %.3f %.3f H %.3f" '
             'fill="none" stroke="#f3f4f6" stroke-width="1.1" stroke-linecap="round" stroke-linejoin="round"/>')%(
                 x-size*.64,axis,size*.13,-size*.075,x-size*.35,bottom,x,top,width-1)
        iy=axis-size*.17
        svg=move(radicand,x+1,0)+pen+move(index,0,iy)
        return Box(width,max(-top+1,index.above-iy),max(radicand.below,bottom+1),svg)
    if tag=='mathfrac' and len(children)==2:
        top=layout(children[0],size*.85,depth+1);bottom=layout(children[1],size*.85,depth+1)
        width=max(top.width,bottom.width)+8;axis=-size*.25;gap=max(2,size*.12)
        ty=axis-gap-top.below;by=axis+gap+bottom.above
        svg=move(top,(width-top.width)/2,ty)+move(bottom,(width-bottom.width)/2,by)+'<path d="M 1 %.3f H %.3f" fill="none" stroke="#f3f4f6" stroke-width="1.1"/>'%(axis,width-1)
        return Box(width,max(0,top.above-ty),max(0,by+bottom.below),svg)
    x=0;above=below=0;parts=[];i=0
    while i<len(children):
        child=children[i]
        if isinstance(child,list) and child[0] in ('sup','sub'):
            # Paired scripts share x, not two separate horizontal advances.
            scripts=[child];i+=1
            if i<len(children) and isinstance(children[i],list) and children[i][0] in ('sup','sub') and children[i][0]!=child[0]:scripts.append(children[i]);i+=1
            width=0
            for script in scripts:
                b=layout(['span',script[1]],size*.72,depth+1);shift=-size*.46 if script[0]=='sup' else size*.28
                parts.append(move(b,x+.3,shift));width=max(width,b.width+.3);above=max(above,b.above-shift);below=max(below,b.below+shift)
            x+=width;continue
        b=layout(child,size,depth+1);parts.append(move(b,x,0));x+=b.width;above=max(above,b.above);below=max(below,b.below);i+=1
    body=''.join(parts)
    if tag=='mathbox':
        child=Box(x,above,below,body);body=move(child,5,0)+'<rect x=".6" y="%.3f" width="%.3f" height="%.3f" rx="2" fill="none" stroke="#b8bdc5" stroke-width="1"/>'%(-above-3,x+9,above+below+6)
        x+=10;above+=4;below+=4
    if tag=='b':body='<g font-weight="bold">'+body+'</g>'
    if tag=='i':body='<g font-style="italic">'+body+'</g>'
    return Box(x,above,below,body)

def font_family():
    from PySide6.QtGui import QGuiApplication
    return _font_family(bool(QGuiApplication.instance()))

@lru_cache(maxsize=2)
def _font_family(gui):
    from PySide6.QtGui import QFontDatabase
    if not gui:return 'DejaVu Sans'
    fonts=set(QFontDatabase.families())
    return next((f for f in ('Segoe UI Variable Text','Segoe UI','Noto Sans','DejaVu Sans') if f in fonts),'DejaVu Sans')

def vector_html(validated_html,source):
    return _vector_html(validated_html,source,font_family())

@lru_cache(maxsize=256)
def _vector_html(validated_html,source,family):
    if len(validated_html)>18000:raise ValueError('Vector limit')
    tree=Tree();tree.feed(validated_html)
    if len(tree.stack)!=1:raise ValueError('Unclosed vector content')
    box=layout(tree.root);width=math.ceil(box.width+6);height=math.ceil(box.above+box.below+6)
    if width>2048 or height>512 or width*height>160000:raise ValueError('Vector dimensions')
    svg=('<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d">'
        '<g fill="#f3f4f6" font-family="%s">%s</g></svg>')%(width*3,height*3,width,height,escape(family,quote=True),move(box,3,box.above+3))
    data=base64.b64encode(svg.encode()).decode()
    return '<img src="data:image/svg+xml;base64,%s" width="%d" height="%d" alt="%s" style="vertical-align:middle;">'%(data,width,height,escape(source,quote=True))
