"""Disposable process-isolation proof; intentionally synthetic, no capture or sockets."""
import ctypes as c, os, struct, subprocess, sys, time, unittest
from ctypes import wintypes as w
from pathlib import Path
from queue import Queue,Empty
from threading import Thread

ENTRY=Path(__file__).resolve()
FRAME=struct.Struct('!II')
# A full 1920x1200 NV12 fixture, immutable over anonymous pipes.
SIZE=1920*1200*3//2
MAGIC=b'G'
USA=b'C'

class Basic(c.Structure):
    _fields_=[('PerProcessUserTimeLimit',c.c_longlong),('PerJobUserTimeLimit',c.c_longlong),
      ('LimitFlags',w.DWORD),('MinimumWorkingSetSize',c.c_size_t),
      ('MaximumWorkingSetSize',c.c_size_t),('ActiveProcessLimit',w.DWORD),
      ('Affinity',c.c_size_t),('PriorityClass',w.DWORD),('SchedulingClass',w.DWORD)]
class Io(c.Structure):
    _fields_=[(name,c.c_uint64) for name in ('ReadOperationCount','WriteOperationCount','OtherOperationCount',
      'ReadTransferCount','WriteTransferCount','OtherTransferCount')]
class Extended(c.Structure):
    _fields_=[('BasicLimitInformation',Basic),('IoInfo',Io),('ProcessMemoryLimit',c.c_size_t),
      ('JobMemoryLimit',c.c_size_t),('PeakProcessMemoryUsed',c.c_size_t),('PeakJobMemoryUsed',c.c_size_t)]

def child():
    # The parent does not send any command until the job is configured.
    frame=bytes([128])*SIZE
    for index in range(512):
        command=sys.stdin.buffer.read(1)
        if not command:return
        if command==USA:os._exit(71)  # explicit synthetic crash, not an exception probe
        if command!=MAGIC:raise SystemExit(2)
        sys.stdout.buffer.write(FRAME.pack(index,SIZE))
        sys.stdout.buffer.write(frame)
        sys.stdout.buffer.flush()

class Sidecar:
    def __init__(self):
        self.kernel=k=c.WinDLL('kernel32',use_last_error=True)
        k.CreateJobObjectW.argtypes=(c.c_void_p,w.LPCWSTR);k.CreateJobObjectW.restype=w.HANDLE
        k.SetInformationJobObject.argtypes=(w.HANDLE,c.c_int,c.c_void_p,w.DWORD)
        k.AssignProcessToJobObject.argtypes=(w.HANDLE,w.HANDLE)
        k.CloseHandle.argtypes=(w.HANDLE,)
        self.job=k.CreateJobObjectW(None,None)
        if not self.job:raise c.WinError(c.get_last_error())
        self.proc=None
        try:
            limits=Extended()
            limits.BasicLimitInformation.LimitFlags=0x2000 # JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
            if not k.SetInformationJobObject(self.job,9,c.byref(limits),c.sizeof(limits)):
                raise c.WinError(c.get_last_error())
            self.proc=subprocess.Popen([sys.executable,'-B',str(ENTRY),'--child'],
                stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,
                close_fds=True,creationflags=subprocess.CREATE_NO_WINDOW)
            if not k.AssignProcessToJobObject(self.job,w.HANDLE(int(self.proc._handle))):
                raise c.WinError(c.get_last_error())
            self.frames=Queue(maxsize=1)
            self.reader=Thread(target=self._read,daemon=True,name='prototype-owned-frame-reader')
            self.reader.start()
        except BaseException:
            self.close()
            raise
    def _read(self):
        try:
            while True:
                data=self.proc.stdout.read(FRAME.size)
                if len(data)!=FRAME.size:break
                idx,n=FRAME.unpack(data)
                if n!=SIZE:raise ValueError('Frame bounds')
                data=self.proc.stdout.read(n)
                if len(data)!=n:break
                if not self.frames.empty():self.frames.get_nowait()
                self.frames.put_nowait((idx,data))
        finally:
            self.dead=True
    def send(self,x):
        self.proc.stdin.write(x)
        self.proc.stdin.flush()
    def get(self,timeout=2):
        try:return self.frames.get(timeout=timeout)
        except Empty:raise TimeoutError('No owned frame')
    def close(self):
        if self.job:
            self.kernel.CloseHandle(self.job)
            self.job=None
        if self.proc:
            if self.proc.poll() is None:
                try:self.proc.wait(2)
                except subprocess.TimeoutExpired:self.proc.kill();self.proc.wait(2)
            self.proc.stdin.close();self.proc.stdout.close()
    def __enter__(self):return self
    def __exit__(self,*a):self.close()

class Isolation(unittest.TestCase):
    def test_full_size_crash_then_recovery_without_parent_exit(self):
        with Sidecar() as s:
            s.send(MAGIC)
            idx,held=s.get();self.assertEqual(idx,0)
            s.send(MAGIC);self.assertEqual(s.get()[0],1)
            s.send(USA);self.assertEqual(s.proc.wait(2),71)
            self.assertEqual(len(held),SIZE);self.assertEqual(held[0],128)
        with Sidecar() as fresh:
            fresh.send(MAGIC);self.assertEqual(fresh.get()[0],0)
    def test_ipc_cost_12_full_size_frames(self):
        delays=[]
        with Sidecar() as s:
            for _ in range(14):
                start=time.perf_counter()
                s.send(MAGIC);self.assertEqual(len(s.get()[1]),SIZE)
                delays.append((time.perf_counter()-start)*1000)
        from statistics import median
        values=sorted(delays[2:])
        print('owned-frame pipe p50/p95 ms',round(median(values),2),round(values[int(.95*(len(values)-1))],2),flush=True)

if __name__=='__main__':
    if sys.argv[1:]==['--child']:child()
    else:unittest.main()
