"""Assistant Markdown + bounded math + validated citations; never raw HTML."""
from html import escape
import re
from ui.message_blocks import render_blocks
from ui.message_math import display_formula_html, typeset_formula_html
from ui.security import http_url

# Code wins over math/links; fenced blocks are handled before this tokenizer.
# Undelimited TeX is recognized only for explicit two-group fraction commands.
# Group nesting is bounded here and in the math parser; other bare slashes
# remain text. Code and standard math tokens take precedence.
_FRACTION_GROUP=r'[{][^{}]*[}]'
for _ in range(7):
    _FRACTION_GROUP=r'[{](?:[^{}]|'+_FRACTION_GROUP+r')*[}]'
# Match exact backtick runs, so literal backticks and formulas are protected
# together. Permit a doubled delimiter pair (not doubled TeX commands).
TOKEN=re.compile(
    r'(?P<code>(?<!\x60)(?P<ticks>\x60+)(?!\x60)(?P<literal>[^\n]*?)(?<!\x60)(?P=ticks)(?!\x60))'
    r'|(?<!\\)(?P<iprefix>\\{1,2})\((?P<inline>.*?)(?<!\\)(?P=iprefix)\)'
    r'|(?<!\\)(?P<dprefix>\\{1,2})\[(?P<display>.*?)(?<!\\)(?P=dprefix)\]'
    r'|\$\$(?P<dollars>.*?)\$\$|(?<![\\\w])\$(?!\s)(?P<single>[^$\n]+?)(?<![\\\s])\$(?!\w)'
    r'|(?P<destination>(?<=\]\()[^\s)]+)|(?P<fraction>(?<!\\)\\(?:frac|dfrac|tfrac)[ \t]*'
    +_FRACTION_GROUP+r'[ \t]*'+_FRACTION_GROUP+r')|(?P<bare>(?<!\]\()https?://[^\s<>]+)',re.S)

def render_message(text,citations=()):
    if not isinstance(text,str):return {'html':'','links':[],'unsupported_math':0}
    text=text[:64000];protected={};originals={};display_blocks={};count=0;unsupported=0;links=set()
    nonce='LUMAFORMATTOKEN'
    while nonce in text:nonce+='X'
    def protect(html,original=None):
        token=nonce+str(len(protected))+'END';protected[token]=html
        if original is not None:originals[token]=original
        return token
    # Validated evidence is protected BEFORE Markdown changes character offsets.
    for span in reversed(citations):
        if span['end']>len(text):continue
        label=text[span['start']:span['end']];url=span['url']
        text=text[:span['start']]+protect('<a href="'+escape(url,quote=True)+'">'+escape(label)+'</a>',label)+text[span['end']:]
        links.add(url)
    def replace(match):
        nonlocal count,unsupported
        raw=match[0]
        if match['code']:
            literal=match['literal']
            for token,original in originals.items():literal=literal.replace(token,original)
            if literal.startswith(' ') and literal.endswith(' ') and literal.strip():literal=literal[1:-1]
            return protect('<code>'+escape(literal)+'</code>')
        if match['destination']:return raw
        if match['bare']:
            url=raw.rstrip('.,;:!?')
            while url.endswith(')') and url.count(')')>url.count('('):url=url[:-1]
            try:url=http_url(url)
            except ValueError:return raw
            links.add(url)
            return protect('<a href="'+escape(url,quote=True)+'">'+escape(url)+'</a>')+raw[len(url):]
        body=next(match[k] for k in ('inline','display','dollars','single','fraction') if match[k] is not None)
        if count>=256:unsupported+=1;return protect('<code>'+escape(raw)+'</code>')
        display=match['display'] is not None or match['dollars'] is not None
        try:html=display_formula_html(body) if display else typeset_formula_html(body)
        except ValueError:unsupported+=1;return protect('<code>'+escape(raw)+'</code>')
        count+=1
        if display:
            token=protect(html)
            display_blocks[token]=html if html.startswith('<table ') else '<p align="center" style="margin-top:8px;margin-bottom:8px;">'+html+'</p>'
            prefix=match.string[match.string.rfind('\n',0,match.start())+1:match.start()]
            indent=re.match(r' *',prefix)[0]
            if re.match(r'^\s*(?:[-+*]|\d{1,6}[.)])\s+',prefix):indent+='    '
            return '\n'+indent+token+'\n'+indent
        return protect(html)
    # Do not interpret code fences or inline code as math or active bare URLs.
    lines=[];chunk=[];fence=None
    def flush():
        if chunk:lines.append(TOKEN.sub(replace,''.join(chunk)));chunk.clear()
    for line in text.splitlines(keepends=True):
        mark=re.match(r'^\s{0,3}(`{3,}|~{3,})',line)
        if mark:
            flush()
            if fence is None:fence=(mark[1][0],len(mark[1]))
            elif mark[1][0]==fence[0] and len(mark[1])>=fence[1] and not line[mark.end():].strip():fence=None
            lines.append(line);continue
        if fence:
            for token,original in originals.items():line=line.replace(token,original)
            lines.append(line)
        elif re.match(r'^\s{0,3}\[[^\]]+\]:',line):flush();lines.append(line)
        else:chunk.append(line)
    flush()
    parts,markdown_links=render_blocks(''.join(lines),display_blocks);html=''.join(parts)
    # These tokens represent rich fragments; substitute in text nodes only.
    # A provider citation span can overlap URL characters, and a fragment
    # must never become part of an HTML attribute.
    tokens=re.compile(r'<[^>]*>|'+nonce+r'\d+END')
    html=tokens.sub(lambda match:protected.get(match[0],match[0]),html)
    return {'html':html,'links':sorted(links|markdown_links),'unsupported_math':unsupported}
