"""Dysland native extension, driven only over the authorized Galaxy USB link."""
from pathlib import Path
import ctypes as C
from ctypes import wintypes as W
import json, os, re, subprocess, sys, time

ROOT=Path(__file__).resolve().parent
from config import user_dir, load_pair
CONFIG=load_pair()
BIN=CONFIG.bin_dir
ADB=BIN/'adb.exe'
SERIAL=CONFIG.serial
SPEC="640x360/160"
APPROVED_TITLE="Galaxy - Monitor Full HD"
DEFAULTS={"mode":"1080p","density":160,"side":"left","projection":"native"}
QUALITY="20M"
TITLE="Dysland - Monitor do Galaxy"
STATE=user_dir()/"owned-native-display.json"
PREF=user_dir()/"native-display-settings.json"
U=C.WinDLL("user32",use_last_error=True)
K=C.WinDLL("kernel32",use_last_error=True)
def bind(lib,name,res,*args):
    fn=getattr(lib,name);fn.restype=res;fn.argtypes=args;return fn
ENUM=C.WINFUNCTYPE(W.BOOL,W.HWND,W.LPARAM)
enum=bind(U,"EnumWindows",W.BOOL,ENUM,W.LPARAM)
title=bind(U,"GetWindowTextW",C.c_int,W.HWND,W.LPWSTR,C.c_int)
thread=bind(U,"GetWindowThreadProcessId",W.DWORD,W.HWND,C.POINTER(W.DWORD))
proc_open=bind(K,"OpenProcess",W.HANDLE,W.DWORD,W.BOOL,W.DWORD)
proc_name=bind(K,"QueryFullProcessImageNameW",W.BOOL,W.HANDLE,W.DWORD,W.LPWSTR,C.POINTER(W.DWORD))
proc_close=bind(K,"CloseHandle",W.BOOL,W.HANDLE)
foreground=bind(U,"GetForegroundWindow",W.HWND)
visible=bind(U,"IsWindowVisible",W.BOOL,W.HWND)
iconic=bind(U,"IsIconic",W.BOOL,W.HWND)
show=bind(U,"ShowWindow",W.BOOL,W.HWND,C.c_int)
front=bind(U,"SetForegroundWindow",W.BOOL,W.HWND)
post=bind(U,"PostMessageW",W.BOOL,W.HWND,W.UINT,W.WPARAM,W.LPARAM)

def windows_viewer():
    found=[]
    @ENUM
    def each(hwnd,unused):
        buf=C.create_unicode_buffer(200)
        if title(hwnd,buf,len(buf)) and buf.value in (TITLE,APPROVED_TITLE):
            pid=W.DWORD()
            thread(hwnd,C.byref(pid))
            if buf.value==APPROVED_TITLE and read(STATE,{}).get("viewer_pid")!=pid.value:return True
            p=proc_open(0x1000,False,pid.value)
            if p:
                try:
                    path=C.create_unicode_buffer(32768);n=W.DWORD(len(path))
                    if proc_name(p,0,path,C.byref(n)) and Path(path.value)==BIN/"scrcpy.exe":found.append((int(hwnd),pid.value))
                finally:proc_close(p)
        return True
    enum(each,0)
    return found[0] if len(found)==1 else None

def read(path,default):
    try:return json.loads(path.read_text(encoding="utf-8"))
    except (OSError,ValueError):return default

def write(path,data):
    tmp=path.with_suffix(".tmp");tmp.write_text(json.dumps(data),encoding="utf-8");tmp.replace(path)

def shell(*args,timeout=5):
    try:
        r=subprocess.run([str(ADB),"-s",SERIAL,"shell",*map(str,args)],capture_output=True,
                text=True,encoding="utf-8",errors="replace",timeout=timeout,creationflags=subprocess.CREATE_NO_WINDOW)
    except (OSError,subprocess.TimeoutExpired) as e:raise RuntimeError("O Galaxy não respondeu pelo cabo USB.") from e
    body=r.stdout+r.stderr
    if r.returncode or re.search("Exception|Unknown command|Invalid argument|Error:",body,re.I):
        raise RuntimeError("O Galaxy não aceitou a configuração da tela.")
    return r.stdout

def setting():return shell("settings","get","global","overlay_display_devices").strip()

def display():
    dump=shell("dumpsys","display")
    m=re.search(r'mBaseDisplayInfo=DisplayInfo\{[^\n]*displayId (\d+)[^\n]*uniqueId "overlay:1"',dump)
    return int(m[1]) if m else None

def frame():
    blocks=re.split(r"(?m)(?=^\s*Window #\d+ Window\{)",shell("dumpsys","window","windows"))
    fx=[]
    for b in blocks:
        if not all(x in b for x in ("ty=DISPLAY_OVERLAY","mOwnerUid=1000","mDisplayId=0","Surface: shown=true")):continue
        m=re.search(r"parent=\[(\d+),(\d+)\]\[(\d+),(\d+)\].*?\bframe=\[(\d+),(\d+)\]\[(\d+),(\d+)\]",b)
        if m:fx.append(tuple(map(int,m.groups())))
    return fx[0] if len(fx)==1 else None

def park():
    # Scale only the system preview, not the logical desktop or cursor mapping.
    for _ in range(10):
        f=frame()
        if f:break
        time.sleep(.12)
    if not f:return False
    _,_,w,h,x,y,r,b=f
    if (r-x,b-y)==(192,108):return True
    if not ((r-x,b-y)==(320,180) and 0<=x<r<=w and 0<=y<b<=h and y<(y+b)*.55<b):
        return False
    remote="/data/local/tmp/dysland-overlay-pinch.jar"
    subprocess.run([str(ADB),"-s",SERIAL,"push",str(user_dir()/"helpers"/"OverlayPinch.jar"),remote],
                   capture_output=True,check=True,timeout=5,creationflags=subprocess.CREATE_NO_WINDOW)
    shell("CLASSPATH="+remote,"app_process","/system/bin","OverlayPinch",x,y,r,b)
    for _ in range(10):
        f=frame()
        if f and (f[6]-f[4],f[7]-f[5])==(192,108):return True
        time.sleep(.12)
    return False

SIDES={"left":("LEFT","RIGHT"),"right":("RIGHT","LEFT"),
       "top":("TOP","BOTTOM"),"bottom":("BOTTOM","TOP")}

def topology(id, side):
    return shell("CLASSPATH=/data/local/tmp/dysland-topology.jar","app_process",
                 "/system/bin","DyslandTopology",id,side).strip()

def place_display(id, side):
    if side not in SIDES:raise ValueError("Posição inválida.")
    remote="/data/local/tmp/dysland-topology.jar"
    subprocess.run([str(ADB),"-s",SERIAL,"push",str(user_dir()/"helpers"/"DyslandTopology.jar"),remote],
                   capture_output=True,check=True,timeout=5,creationflags=subprocess.CREATE_NO_WINDOW)
    original=topology(id,"get")
    if original not in SIDES:raise RuntimeError("O Android não retornou a posição da segunda tela.")
    forward,back=SIDES[side]
    def graph_has(graph,a,b,direction):
        start=f"displayId({a}):AdjacentDisplays:"
        row=next((s for s in graph.splitlines() if start in s),"")
        return f"displayId: {b}, position: {direction}," in row
    try:
        if original!=side and topology(id,side)!="OK":
            raise RuntimeError("O Galaxy não aceitou a posição.")
        for _ in range(8):
            graph=shell("dumpsys","input")
            if graph_has(graph,0,id,forward) and graph_has(graph,id,0,back):return
            time.sleep(.1)
        raise RuntimeError("O mapa do mouse não confirmou a posição.")
    except Exception:
        if side!=original:
            try:topology(id,original)
            except Exception:pass
        raise

def configure_projection(id, projection):
    if projection not in ("native","auto"):raise ValueError("Escala do mouse inválida.")
    shell("wm","scaling","off" if projection=="native" else "auto","-d",id)
    if projection=="auto":return
    pixel_frames=re.compile(r"logicalFrame=\[(-?\d+), (-?\d+), (-?\d+), (-?\d+)\], physicalFrame=\[(-?\d+), (-?\d+), (-?\d+), (-?\d+)\]")
    for _ in range(4):
        dump=shell("dumpsys","input")
        line=next((s for s in dump.splitlines() if f"uniqueId \"overlay:1\"" in s and f"displayId={id}," in s),None)
        if line is None:
            line=next((s for s in dump.splitlines() if f"Viewport VIRTUAL: displayId={id}, uniqueId=overlay:1," in s),None)
        match=pixel_frames.search(line or "")
        if match:
            x,y,r,b,px,py,pr,pb=map(int,match.groups())
            if (r-x,b-y)==(pr-px,pb-py):return
        time.sleep(.12)
    shell("wm","scaling","auto","-d",id)
    raise RuntimeError("O Galaxy não confirmou a escala 1:1; reativei a escala automática.")

def configure(id,mode=None,density=None,side=None,projection=None):
    if id<=0 or id!=display() or setting()!=SPEC:raise RuntimeError("A tela do Dysland não está ativa.")
    preferred={**DEFAULTS,**read(PREF,{})}
    proposed={**preferred}
    if mode is not None:
        if mode not in ("1080p","720p","retrato"):raise ValueError("Orientação inválida.")
        proposed["mode"]=mode
        w,h={"1080p":(1920,1080),"720p":(1280,720),"retrato":(1080,1920)}[mode]
        shell("wm","size",str(w)+"x"+str(h),"-d",id)
        if f"Override size: {w}x{h}" not in shell("wm","size","-d",id):
            raise RuntimeError("O Galaxy não confirmou a nova resolução.")
    if density is not None:
        if density not in (160,200,240):raise ValueError("Tamanho inválido.")
        proposed["density"]=density
        shell("wm","density",density,"-d",id)
    requested=side if side is not None else proposed.get("side")
    if requested is not None:
        place_display(id,requested)
        proposed["side"]=requested
    if projection is not None or mode is not None:
        chosen=projection if projection is not None else proposed.get("projection","native")
        configure_projection(id,chosen)
        proposed["projection"]=chosen
    write(PREF,proposed)

def state_for(id,pid=None):
    value={"display":id,"spec":SPEC,"unique_id":"overlay:1"}
    if pid is not None:value["viewer_pid"]=pid
    return value

def close_native(push_close=True,expected_pid=None):
    info=read(STATE,{})
    if expected_pid is not None and info.get("viewer_pid")!=expected_pid:return
    id=display()
    current=setting()
    owned=(info.get("spec")==SPEC and info.get("unique_id")=="overlay:1")
    if current==SPEC and id and owned and id==info.get("display"):
        if id!=info.get("display") and not push_close:
            # Android may have rebooted; keep ownership for the next explicit open.
            return
        shell("settings","delete","global","overlay_display_devices")
    if push_close:
        viewer=windows_viewer()
        if viewer and viewer[1]==info.get("viewer_pid"):post(viewer[0],0x0010,0,0)
    STATE.unlink(missing_ok=True)

def open_native():
    current=setting()
    state=read(STATE,{})
    v=windows_viewer()
    id=display()
    owned=state.get("spec")==SPEC and state.get("unique_id")=="overlay:1"
    if v and current==SPEC and id and id==state.get("display") and v[1]==state.get("viewer_pid") and owned:
        if iconic(v[0]):show(v[0],9)
        front(v[0]);return id
    if current!="null" and not (current==SPEC and id and owned and id==state.get("display")):
        raise RuntimeError("Ja tem outra tela simulada em uso. Nao alterei.")
    if v:
        if not owned or v[1]!=state.get("viewer_pid"):
            raise RuntimeError("Ja existe outro visor do Galaxy. Nao fechei nenhuma janela.")
        # Detach the old viewer from ownership before closing it so its gear
        # cannot tear down a new Android display after a device restart.
        write(STATE,state_for(id))
        post(v[0],0x0010,0,0)
        for _ in range(18):
            if not windows_viewer():break
            time.sleep(.09)
        else:raise RuntimeError("Nao consegui fechar o visor antigo com seguranca.")
    initial=current=="null"
    p=None
    try:
        if initial:
            shell("settings","put","global","overlay_display_devices",SPEC)
            for _ in range(22):
                time.sleep(.15);id=display()
                if id:break
        if not id:raise RuntimeError("O Android nao criou a segunda tela.")
        write(STATE,state_for(id))
        cfg={**DEFAULTS,**read(PREF,{})}
        configure(id,cfg["mode"],cfg["density"],cfg["side"],cfg["projection"])
        if not park():raise RuntimeError("O Galaxy nao confirmou a miniatura compacta.")
        graph=shell("dumpsys","input")
        if not (f"displayId(0):AdjacentDisplays:" in graph and f"displayId({id}):AdjacentDisplays:" in graph):
            raise RuntimeError("O Android nao conectou o cursor a segunda tela.")

        # Do not persist scrcpy output containing device identifiers.
        p=subprocess.Popen([str(BIN/"scrcpy.exe"),"--serial="+SERIAL,f"--display-id={id}",
             "--no-control","--no-audio","--no-clipboard-autosync","--window-title="+TITLE,
             "--window-x=50","--window-y=50","--fullscreen","--max-fps=60","--video-bit-rate="+QUALITY],
             cwd=str(BIN),stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,creationflags=subprocess.CREATE_NO_WINDOW)
        write(STATE,state_for(id,p.pid))
        for _ in range(45):
            if p.poll() is not None:
                raise RuntimeError("O scrcpy encerrou antes de mostrar a segunda tela.")
            shown=windows_viewer()
            if shown and shown[1]==p.pid:
                break
            time.sleep(.10)
        else:
            raise RuntimeError("O scrcpy nao apresentou o visor esperado.")
        subprocess.Popen([sys.executable,"-B",str(ROOT/"native-ui.pyw"),str(id),str(p.pid)],cwd=str(ROOT),
                        creationflags=subprocess.CREATE_NO_WINDOW)
        return id
    except Exception:
        if p and p.poll() is None:p.terminate()
        if initial and setting()==SPEC:
            shell("settings","delete","global","overlay_display_devices")
            STATE.unlink(missing_ok=True)
        raise
