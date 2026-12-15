"""Bounded native Qt typography. No eval, external renderer, file or network."""
from html import escape
from html.parser import HTMLParser
import base64
import re
from functools import lru_cache

SYMBOLS=dict(zip('alpha beta gamma delta epsilon theta lambda mu pi rho sigma phi omega Delta Sigma Omega infty partial nabla cdot times div pm mp le leq ge geq neq approx equiv to rightarrow leftarrow in notin subset cup cap forall exists sum prod int iint oint'.split(),'α β γ δ ε θ λ μ π ρ σ φ ω Δ Σ Ω ∞ ∂ ∇ · × ÷ ± ∓ ≤ ≤ ≥ ≥ ≠ ≈ ≡ → → ← ∈ ∉ ⊂ ∪ ∩ ∀ ∃ ∑ ∏ ∫ ∬ ∮'.split()))
# Fixed mathematical operator vocabulary, not arbitrary TeX commands.
# Keep the Portuguese sine notation as a fixed, inert operator in math only.
NAMED_OPERATORS=frozenset(('sin','sen','cos','tan','cot','sec','csc','sinh','cosh','tanh',
    'arcsin','arccos','arctan','ln','log','exp','lim','liminf','limsup','max','min',
    'sup','inf','argmax','argmin','det','gcd','deg','dim','ker','Pr'))
SYMBOLS.update({s:s for s in NAMED_OPERATORS})
SYMBOLS.update({'ell':'ℓ','varepsilon':'ε','varphi':'φ','vartheta':'ϑ','perp':'⊥','parallel':'∥','angle':'∠','triangle':'△','degree':'°',
                'cdots':'⋯','ldots':'…','dots':'…','ne':'≠','leqslant':'≤','geqslant':'≥'})
SYMBOLS.update({'Rightarrow':'⇒','Leftarrow':'⇐','Leftrightarrow':'⇔','implies':'⇒','iff':'⇔','mapsto':'↦','lvert':'|','rvert':'|','langle':'⟨','rangle':'⟩'})
SYMBOLS.update({'Longrightarrow':'⇒','Longleftarrow':'⇐','Longleftrightarrow':'⇔','longrightarrow':'→','longleftarrow':'←','longleftrightarrow':'↔'})
RELATIONS=set('=<>≤≥≠≈≡→←∈∉⊂∪∩⊥∥⇒⇐⇔↦')
OPERATORS=set('+−±∓·×÷')
BLACKBOARD=dict(zip('CNPQRZHK','ℂℕℙℚℝℤℍ𝕂'))
DELIMITER_SIZES=frozenset(size+side for size in ('big','Big','bigg','Bigg')
                          for side in ('','l','r','m'))

@lru_cache(maxsize=256)
def boxed_html(html):
    """Self-contained SVG: Qt rich text does not draw borders around spans.

    Only our escaped, bounded math HTML enters this converter. SVG has no
    scripts, external references or user-provided attributes.
    """
    class Runs(HTMLParser):
        def __init__(self):
            super().__init__();self.state=[(16.,19.,'normal')];self.runs=[]
        def handle_starttag(self,tag,attrs):
            size,y,weight=self.state[-1]
            if tag in ('sup','sub'):size*=.72;y+=(-6 if tag=='sup' else 4)
            if tag=='b':weight='bold'
            self.state.append((size,y,weight))
        def handle_endtag(self,tag):
            if len(self.state)>1:self.state.pop()
        def handle_data(self,data):
            self.runs.append((data,*self.state[-1]))
    parser=Runs();parser.feed(html);x=6.;parts=[];plain=[]
    for text,size,y,weight in parser.runs:
        # Use a monospaced face so advance is deterministic without a GUI.
        parts.append('<text x="'+str(round(x,2))+'" y="'+str(round(y,2))+
                     '" font-size="'+str(size)+'" font-weight="'+weight+'">'+escape(text)+'</text>')
        x+=len(text)*size*.603;plain.append(text)
    width=max(22,round(x+6));height=30
    svg=('<svg xmlns="http://www.w3.org/2000/svg" width="'+str(width)+'" height="30" viewBox="0 0 '+str(width)+' 30">'+
         '<rect x="0.75" y="0.75" width="'+str(width-1.5)+'" height="28.5" rx="1" fill="none" stroke="#f3f4f6" stroke-width="1.2"/>'+
         '<g fill="#f3f4f6" font-family="DejaVu Sans Mono,monospace">'+''.join(parts)+'</g></svg>')
    source='data:image/svg+xml;base64,'+base64.b64encode(svg.encode()).decode()
    return '<img src="'+source+'" width="'+str(width)+'" height="'+str(height)+'" alt="'+escape(''.join(plain),quote=True)+'" style="vertical-align:middle;">'

def display_formula_html(text):
    if not isinstance(text,str) or len(text)>2048 or text.count('\\')>100:raise ValueError('Formula limit')
    environment=re.fullmatch(r'\s*\\begin\{(aligned|gathered)\}(.*?)\\end\{\1\}\s*',text,re.S)
    if environment is None:
        # Models sometimes put two complete equations on separate physical
        # lines with a standalone TeX word as a connector. Treat that form
        # as stacked display lines so an SVG doesn't outgrow a narrow chat.
        rows=[line.strip() for line in text.splitlines() if line.strip()]
        connector=r'(?:\\(?:qquad|quad)\s*)*\\text\{\s*(?:e|ou|and|or)\s*\}(?:\s*\\(?:qquad|quad))*'
        if len(rows)==3 and re.fullmatch(connector,rows[1]):
            try:
                rendered=[typeset_formula_html(row) for row in rows]
            except ValueError:
                pass  # An actual split within a TeX group is still whitespace.
            else:
                return '<table align="center" cellspacing="0" cellpadding="2">'+''.join(
                    '<tr><td align="center">'+row+'</td></tr>' for row in rendered)+'</table>'
        return typeset_formula_html(text)
    rows=environment[2].strip().split(r'\\')
    if not 1<=len(rows)<=16:raise ValueError('Display row limit')
    output=[]
    for row in rows:
        if not row.strip():raise ValueError('Empty display row')
        parts=re.split(r'(?<!\\)&',row) if environment[1]=='aligned' else [row]
        if len(parts)>2:raise ValueError('Unsupported display columns')
        if len(parts)==2:
            cells='<td align="right">'+typeset_formula_html(parts[0])+'</td><td align="left">'+typeset_formula_html(parts[1])+'</td>'
        else:
            cells='<td colspan="2" align="center">'+typeset_formula_html(parts[0])+'</td>'
        output.append('<tr>'+cells+'</tr>')
    return '<table align="center" cellspacing="0" cellpadding="2">'+''.join(output)+'</table>'

def formula_html(text, *, vector=False):
    if not isinstance(text,str) or len(text)>2048 or text.count('\\')>100:raise ValueError('Formula limit')
    pos=0
    def skip_space():
        nonlocal pos
        while pos<len(text) and text[pos].isspace():pos+=1
    def group(depth):
        nonlocal pos
        skip_space()
        if depth>16 or pos>=len(text):raise ValueError('Invalid group')
        if text[pos]=='{':
            pos+=1;return sequence(depth+1,True)
        return atom(depth+1)
    def literal_group():
        nonlocal pos
        skip_space()
        if pos>=len(text) or text[pos]!='{':raise ValueError('Invalid text group')
        pos+=1;start=pos;level=1
        while pos<len(text):
            c=text[pos];pos+=1
            if c=='{':level+=1
            if c=='}':level-=1
            if not level:return escape(text[start:pos-1])
            if level>16:raise ValueError('Formula depth')
        raise ValueError('Unclosed group')
    def atom(depth,previous=''):
        nonlocal pos
        c=text[pos];pos+=1
        if c=='\\':
            match=re.match(r'[A-Za-z]+|.',text[pos:])
            if not match:raise ValueError('Unfinished command')
            name=match[0];pos+=len(name)
            if name in SYMBOLS:
                value=SYMBOLS[name]
                # Keep named operators legible beside a bare argument, while
                # scripts such as A_{\max} remain compact without trailing gap.
                if name in NAMED_OPERATORS:
                    following=text[pos:].lstrip()
                    command=re.match(r'\\([A-Za-z]+)',following)
                    argument=following and (following[0].isalnum() or
                        (command and SYMBOLS.get(command[1],'').isalpha()))
                    joined=previous.endswith('}') or previous[-1:].isalnum()
                    return ('\u2009' if joined else '')+escape(value)+('\u2009' if argument else '')
                return (' '+escape(value)+' ') if value in RELATIONS|OPERATORS else escape(value)
            if name in ('frac','dfrac','tfrac'):
                a,b=group(depth),group(depth)
                if vector:return '<mathfrac><span>'+a+'</span><span>'+b+'</span></mathfrac>'
                return '<span><sup>'+a+'</sup>⁄<sub>'+b+'</sub></span>'
            if name=='sqrt':
                skip_space();index=''
                if pos<len(text) and text[pos]=='[':
                    end=text.find(']',pos+1)
                    if end<0 or not re.fullmatch(r'[0-9]{1,3}',text[pos+1:end]):raise ValueError('Invalid root')
                    index=text[pos+1:end];pos=end+1
                body=group(depth)
                if vector:return '<mathroot><span>'+body+'</span><span>'+index+'</span></mathroot>'
                return ('<sup>'+index+'</sup>' if index else '')+'√('+body+')'
            if name in ('boxed','fbox'):
                content=group(depth)
                if '<img ' in content:raise ValueError('Nested box')
                return '<mathbox>'+content+'</mathbox>' if vector else boxed_html(content)
            if name=='underbrace':
                content=group(depth)
                skip_space();label=''
                if pos<len(text) and text[pos]=='_':
                    pos+=1;label=group(depth)
                if vector:
                    return '<mathunderbrace><span>'+content+'</span><span>'+label+'</span></mathunderbrace>'
                return content+('<sub>'+label+'</sub>' if label else '')
            if name in ('text','textrm','operatorname'):
                return '<span>'+literal_group()+'</span>'
            if name=='mathbb':
                # TeX permits a single unbraced token as well as a group.
                skip_space()
                if pos<len(text) and text[pos] in BLACKBOARD:
                    value=text[pos];pos+=1
                else:value=literal_group()
                if value in BLACKBOARD:return BLACKBOARD[value]
                raise ValueError('Unsupported blackboard symbol')
            if name in ('mathrm','mathbf','mathit'):
                tag={'mathbf':'b','mathit':'i'}.get(name,'span')
                return '<'+tag+'>'+group(depth)+'</'+tag+'>'
            if name in DELIMITER_SIZES or name in ('left','right','displaystyle','textstyle','limits','nolimits'):return ''
            if name in ('quad','qquad'):return ' '*(2 if name=='qquad' else 1)
            if name in (',',';',':',' '):return ' '
            if name=='!':return ''
            if name in ('{','}','%','_','$','#','|','&'):return escape(name)
            raise ValueError('Unsupported command')
        if c in '^_':
            tag='sup' if c=='^' else 'sub';return '<'+tag+'>'+group(depth)+'</'+tag+'>'
        if c=='{':return sequence(depth+1,True)
        if c=='}':raise ValueError('Unexpected group end')
        if c=='-':c='−'
        if c in RELATIONS:return ' '+escape(c)+' '
        if c in OPERATORS:
            # Unary signs stay attached to their value, including exponents.
            unary=c in '+−' and (not previous or previous[-1:] in '([{=<>+−±∓×÷')
            return escape(c) if unary else ' '+escape(c)+' '
        if c.isspace():return ''
        return escape(c)
    def sequence(depth,closing=False):
        nonlocal pos
        if depth>16:raise ValueError('Formula depth')
        output=[];pieces=[];previous=''
        def combined():
            # Slash notation is inferred only inside explicit math, never
            # for ordinary dates, URLs, paths, code or slash chains.
            marks=[index for index,piece in enumerate(pieces) if piece in ('/','⁄')]
            if not vector or not marks:return ''.join(output)
            if ':' in pieces or any(piece.startswith(tuple(chr(92)+name+'{' for name in ('text','textrm','operatorname'))) for piece in pieces):
                return ''.join(output)
            simple=r'[A-Za-z0-9α-ωΑ-Ω]+|[_^](?:[{][^{}]+[}]|[A-Za-z0-9])'
            def symbolic(piece):
                if piece.startswith(chr(92)):return piece[1:] in SYMBOLS and SYMBOLS[piece[1:]].isalpha()
                return re.fullmatch(simple,piece) is not None
            def operand(start,direction):
                i=start
                while 0<=i<len(pieces) and not pieces[i]:i+=direction
                if not 0<=i<len(pieces):return None
                opening,closing=('(',')') if direction==1 else (')','(')
                if pieces[i]==opening:
                    depth=0
                    for j in range(i,len(pieces) if direction==1 else -1,direction):
                        if pieces[j]==opening:depth+=1
                        if pieces[j]==closing:
                            depth-=1
                            if depth==0:return sorted((i,j))
                    return None
                if not symbolic(pieces[i]) and not re.fullmatch(r'[{][^{}]+[}]',pieces[i]):return None
                end=i
                while 0<=end+direction<len(pieces) and symbolic(pieces[end+direction]):
                    end+=direction
                return sorted((i,end))
            ranges=[]
            for slash in marks:
                top,bottom=operand(slash-1,-1),operand(slash+1,1)
                if top is not None and bottom is not None:ranges.append((top,bottom))
            parts=[];cursor=0
            for index,(top,bottom) in enumerate(ranges):
                lo,hi=top[0],bottom[1]
                # Adjacent divisions sharing an operand are ambiguous, e.g.
                # dates and a/b/c; keep those slash characters unchanged.
                if index and ranges[index-1][1][1]>=lo:continue
                if index+1<len(ranges) and ranges[index+1][0][0]<=hi:continue
                a=''.join(output[top[0]:top[1]+1]);b=''.join(output[bottom[0]:bottom[1]+1])
                parts.extend((''.join(output[cursor:lo]),'<mathfrac><span>'+a+'</span><span>'+b+'</span></mathfrac>'))
                cursor=hi+1
            return ''.join(parts)+''.join(output[cursor:])
        while pos<len(text):
            if text[pos]=='}':
                if not closing:raise ValueError('Unexpected group end')
                pos+=1;return combined()
            start=pos;output.append(atom(depth,previous))
            consumed=text[start:pos].strip();pieces.append(consumed)
            if consumed:previous=consumed.replace('-','−')
        if closing:raise ValueError('Unclosed group')
        return combined()
    return sequence(0)


def typeset_formula_html(text):
    """One bounded parser; vector layout only where rich text loses math metrics."""
    html=formula_html(text,vector=True)
    if any(tag in html for tag in ('<sup>','<sub>','<mathbox>','<mathunderbrace>','<mathfrac>','<mathroot>')) and '<img ' not in html:
        from ui.math_layout import vector_html
        return vector_html(html,text)
    return html
