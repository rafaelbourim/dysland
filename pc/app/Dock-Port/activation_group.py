"""Windows interpretation of the original DockActivation.js click policy."""
from collections import defaultdict
from hashlib import blake2s
from pathlib import PureWindowsPath

_SHARED_HOSTS={"python.exe","pythonw.exe","applicationframehost.exe","rundll32.exe","msedgewebview2.exe","java.exe","javaw.exe","dllhost.exe","wwahost.exe"}

def normalize_app_id(value):
    if isinstance(value,str) and 0<len(value)<=128 and all(c.isalnum() or c in ".!_-" for c in value):
        return value
    return ''

def identity_key(path,app_id):
    if app_id:
        valid=normalize_app_id(app_id)
        return ('app',valid) if valid else None
    if path and PureWindowsPath(path).name.casefold() not in _SHARED_HOSTS and "windowsapps" not in path.casefold().split(chr(92)):
        return ('exe',path)
    return None

def grouped_rows(running,paths,order,app_ids=None):
    groups=defaultdict(list)
    keys={}
    for row in running:
        wid=row["id"]
        key=identity_key(paths.get(wid), (app_ids or {}).get(wid))
        keys[wid]=key
        if key:groups[key].append(row)
    rows=[];members={};seen=set()
    for row in running:
        key=keys[row["id"]]
        group=groups.get(key,[])
        if len(group)<2:
            rows.append(row);continue
        if key in seen:continue
        seen.add(key)
        kind,value=key
        identity_seed=value if kind=="exe" else "app:"+value
        ident="group:"+blake2s(identity_seed.encode(),digest_size=12).hexdigest()
        stable=sorted(group,key=lambda r:order[r["id"]])
        members[ident]=(tuple(r["id"] for r in stable),row["id"])
        if kind=="exe":
            paths[ident]=value
        label=PureWindowsPath(value).stem if kind=="exe" else row["title"]
        rows.append(dict(row,id=ident,title=label+f" \u00b7 {len(stable)} janelas",
                         active=any(r["active"] for r in stable),windowCount=len(stable)))
    return rows,members

def current_target(member_ids,topmost,active):
    if not member_ids or topmost not in member_ids:return None
    if active in member_ids:return member_ids[(member_ids.index(active)+1)%len(member_ids)]
    return topmost
