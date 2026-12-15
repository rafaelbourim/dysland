"""Conversation Markdown, based on Atlas parser; independent of Atlas edits."""
from html import escape
import re
from ui.security import http_url


def reference_key(value):return ' '.join(value.casefold().split())


def inline(text,links,refs=None,depth=0):
    refs=refs or {}
    if depth>4:return escape(text)
    pattern=r'`([^`\n]+)`|!\[([^\]]*)\](?:\([^)]*\)|\[[^\]]*\])|\[([^\]]+)\]\(([^\s)]+)\)|\[([^\]]+)\]\[([^\]]*)\]|\*\*\*([^*]+)\*\*\*|(?<!\w)___([^_]+)___(?!\w)|\*\*([^*]+)\*\*|(?<!\w)__([^_]+)__(?!\w)|(?<!\*)\*([^*]+)\*(?!\*)|(?<!\w)_([^_]+)_(?!\w)|~~([^~]+)~~'
    result=[];last=0
    for m in re.finditer(pattern,text):
        result.append(escape(text[last:m.start()]));code,alt,label,url,ref_label,ref,both,both2,bold,bold2,italic,italic2,strike=m.groups()
        if code is not None:result.append('<code>'+escape(code)+'</code>')
        elif alt is not None:result.append(escape(alt)+' [imagem não carregada]')
        elif label is not None or ref_label is not None:
            if ref_label is not None:label=ref_label;url=refs.get(reference_key(ref or label))
            try:url=http_url(url)
            except ValueError:result.append(escape(label))
            else:links.add(url);result.append('<a href="'+escape(url,quote=True)+'">'+escape(label)+'</a>')
        elif both is not None or both2 is not None:
            result.append('<b><i>'+inline(both or both2,links,refs,depth+1)+'</i></b>')
        else:
            tag='b' if bold is not None or bold2 is not None else 'i' if italic is not None or italic2 is not None else 's'
            value=bold if bold is not None else bold2 if bold2 is not None else italic if italic is not None else italic2 if italic2 is not None else strike
            result.append('<'+tag+'>'+inline(value,links,refs,depth+1)+'</'+tag+'>')
        last=m.end()
    result.append(escape(text[last:]));return ''.join(result)


def cells(line):
    values=[];current=[];code=False;escaped=False
    line=line.strip()
    if line.startswith('|'):line=line[1:]
    if line.endswith('|'):
        tail=line[:-1]
        if (len(tail)-len(tail.rstrip('\\')))%2==0:line=tail
    for char in line:
        if escaped:
            if char not in '|\\':current.append('\\')
            current.append(char);escaped=False;continue
        if char=='\\':escaped=True;continue
        if char=='`':code=not code
        if char=='|' and not code:values.append(''.join(current).strip());current=[]
        else:current.append(char)
    if escaped:current.append('\\')
    values.append(''.join(current).strip());return values


def render_blocks(text,display_blocks=None):
    display_blocks=display_blocks or {}
    lines=text.splitlines();refs={};filtered=[];fence=None
    for line in lines:
        mark=re.match(r'^\s{0,3}(`{3,}|~{3,})',line)
        if mark:
            if fence is None:fence=(mark[1][0],len(mark[1]))
            elif mark[1][0]==fence[0] and len(mark[1])>=fence[1] and not line[mark.end():].strip():fence=None
        definition=re.match(r'^\s{0,3}\[([^\]]+)\]:\s*(\S+)\s*$',line) if fence is None else None
        if definition:refs.setdefault(reference_key(definition[1]),definition[2]);continue
        filtered.append(line)
    lines=filtered;parts=[];links=set();stack=[];i=0
    def close_lists():
        while stack:parts.append('</li></'+stack.pop()[1]+'>')
    while i<len(lines):
        line=lines[i]
        if line.strip() in display_blocks:
            indent=len(line)-len(line.lstrip())
            if stack and indent<=stack[-1][0]:close_lists()
            parts.append(display_blocks[line.strip()]);i+=1;continue
        mark=re.match(r'^\s{0,3}(`{3,}|~{3,})(.*)$',line)
        if mark:
            close_lists();kind,length=mark[1][0],len(mark[1]);code=[];i+=1
            while i<len(lines) and not re.fullmatch(r'\s{0,3}'+re.escape(kind)+'{'+str(length)+r',}\s*',lines[i]):code.append(lines[i]);i+=1
            # QTextDocument treats bare <pre> as nonbreakable, regardless of the
            # view's wrap mode. Preserve whitespace without forbidding soft wraps.
            parts.append('<pre style="white-space: pre-wrap">'+escape('\n'.join(code))+'</pre>');i+=1;continue
        # Pipe tables: bounded by existing 64k/32k source limits and 20 columns.
        if i+1<len(lines) and '|' in line:
            heads=cells(line);separators=cells(lines[i+1])
            if 1<len(heads)<=20 and len(heads)==len(separators) and all(re.fullmatch(r':?-{3,}:?',c) for c in separators):
                # A dense table needs a readable cell width instead of one
                # glyph per line; the conversation viewport handles its overflow.
                head_tag='<th width="74">' if len(heads)>=6 else '<th>'
                close_lists();parts.append('<table border="1" cellspacing="0" cellpadding="5"><tr>'+''.join(head_tag+inline(c,links,refs)+'</th>' for c in heads)+'</tr>');i+=2
                count=0
                while i<len(lines) and '|' in lines[i] and count<200:
                    row=cells(lines[i])
                    if len(row)!=len(heads):break
                    parts.append('<tr>'+''.join('<td>'+inline(c,links,refs)+'</td>' for c in row)+'</tr>');i+=1;count+=1
                parts.append('</table>');continue
        item=re.match(r'^(\s*)(?:([-+*])|(\d{1,6})[.)])\s+(.+)$',line)
        if item and re.match(r'^\[[ xX]\] ',item[4]):
            checked=item[4][1] in 'xX'
            line=line[:item.start(4)]+('☑ ' if checked else '☐ ')+item[4][4:]
            item=re.match(r'^(\s*)(?:([-+*])|(\d{1,6})[.)])\s+(.+)$',line)
        if item:
            indent=len(item[1].expandtabs(4));tag='ul' if item[2] else 'ol'
            while stack and indent<stack[-1][0]:parts.append('</li></'+stack.pop()[1]+'>')
            if stack and indent==stack[-1][0]:
                if tag!=stack[-1][1]:parts.append('</li></'+stack.pop()[1]+'>')
                else:parts.append('</li><li>');parts.append(inline(item[4],links,refs));i+=1;continue
            if len(stack)<8:
                start=' start="'+str(int(item[3]))+'"' if tag=='ol' else ''
                parts.append('<'+tag+start+'><li>');stack.append((indent,tag));parts.append(inline(item[4],links,refs))
            else:parts.append('<br>'+inline(item[4],links,refs))
            i+=1;continue
        if stack and not line.strip():
            following=i+1
            while following<len(lines) and not lines[following].strip():following+=1
            if following<len(lines) and (re.match(r'^\s*(?:[-+*]|\d{1,6}[.)])\s+',lines[following]) or len(lines[following])-len(lines[following].lstrip())>stack[-1][0]):
                i+=1;continue
        if stack and line.strip() and len(line)-len(line.lstrip())>stack[-1][0]:
            parts.append('<br>'+inline(line.strip(),links,refs));i+=1;continue
        close_lists()
        heading=re.match(r'^\s{0,3}(#{1,6})\s+(.+)',line)
        if heading:tag='h'+str(len(heading[1]));parts.append('<'+tag+'>'+inline(heading[2],links,refs)+'</'+tag+'>')
        elif i+1<len(lines) and line.strip() and re.fullmatch(r'\s*(?:={3,}|-{3,})\s*',lines[i+1]):
            tag='h1' if '=' in lines[i+1] else 'h2';parts.append('<'+tag+'>'+inline(line,links,refs)+'</'+tag+'>');i+=1
        elif re.fullmatch(r'\s{0,3}(?:\*\s*){3,}|\s{0,3}(?:-\s*){3,}|\s{0,3}(?:_\s*){3,}',line):parts.append('<hr>')
        elif line.startswith('> '):parts.append('<blockquote>'+inline(line[2:],links,refs)+'</blockquote>')
        else:parts.append('<p>'+inline(line,links,refs)+'</p>' if line else '')
        i+=1
    close_lists();return parts,links
