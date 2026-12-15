"""Durable countdowns, including suspend, with injectable clocks for isolated QA."""
import json, math, os, time, uuid
from pathlib import Path
from tempfile import NamedTemporaryFile

class Timers:
    def __init__(self, path=None, wall=time.time, elapsed=time.monotonic, boot=None):
        self.path = Path(path) if path else None
        self.wall = wall
        self.elapsed = elapsed
        # Elapsed deadlines are valid only for this clock session. Disk recovery
        # never compares ticks from different process/boot/Linux clock domains.
        self.boot = boot or uuid.uuid4().hex
        self.rows = []
        self.selected = ''
        self.error = ''
        if self.path:
            try:
                data = json.loads(self.path.read_text())
                if data.get('version') != 1: raise ValueError('version')
                for r in data.get('timers', [])[:32]:
                    if not isinstance(r, dict) or not isinstance(r.get('id'), str): continue
                    if r.get('state') not in ('running', 'paused', 'done'): continue
                    if not all(type(r.get(k)) in (int, float) and math.isfinite(r[k]) and r[k] >= 0 for k in ('duration','remaining','deadline','elapsedDeadline')): continue
                    if not 1 <= r['duration'] <= 86400: continue
                    if not isinstance(r.get('label'), str) or not r['id'] or any(x['id'] == r['id'] for x in self.rows):
                        continue
                    cycle = r.get('cycle', 1)
                    self.rows.append(dict(r, label=r['label'][:80], cycle=cycle if type(cycle) is int and cycle > 0 else 1))
                self.selected = data.get('selected', '')
                self.tick()
            except FileNotFoundError: pass
            except (OSError, ValueError, TypeError, AttributeError, OverflowError): self.error = 'Não foi possível recuperar os temporizadores salvos.'

    def save(self):
        if not self.path: return True
        temporary = None
        try:
            self.path.parent.mkdir(parents=True, exist_ok=True)
            with NamedTemporaryFile(mode='w', dir=self.path.parent, delete=False) as f:
                temporary = f.name
                json.dump({'version':1,'selected':self.selected,'timers':self.rows},f)
                f.flush(); os.fsync(f.fileno())
            os.replace(temporary, self.path)
            self.error = ''
            return True
        except OSError:
            self.error = 'Temporizador em memória; não foi possível salvar para recuperação.'
            return False
        finally:
            if temporary:
                try: os.unlink(temporary)
                except OSError: pass

    def remaining(self, r):
        if r['state'] != 'running': return int(r['remaining'])
        deadline, now = (r['elapsedDeadline'], self.elapsed()) if r.get('boot') == self.boot else (r['deadline'], self.wall())
        return min(int(r['duration']), max(0, math.ceil(deadline - now)))

    def start(self, seconds, label='Temporizador', focus=False, sound=False, cycle=1):
        if type(seconds) is not int or not 1 <= seconds <= 86400 or len(self.rows) >= 32: return ''
        ident = uuid.uuid4().hex
        self.rows.append(dict(id=ident,label=str(label)[:80],duration=seconds,remaining=seconds,
            state='running',deadline=self.wall()+seconds,elapsedDeadline=self.elapsed()+seconds,
            boot=self.boot,focus=bool(focus),cycle=cycle,sound=bool(sound),notified=False))
        self.selected = ident
        self.save()
        return ident

    def act(self, ident, action):
        row = next((r for r in self.rows if r['id']==ident),None)
        if not row or action not in {'select','pause','resume','remove','next'}: return
        if action == 'select': self.selected = ident
        elif action == 'pause' and row['state']=='running':
            row.update(remaining=self.remaining(row),state='paused')
        elif action == 'resume' and row['state']=='paused':
            row.update(state='running',deadline=self.wall()+row['remaining'],elapsedDeadline=self.elapsed()+row['remaining'],boot=self.boot)
        elif action == 'remove': self.rows.remove(row)
        elif action == 'next' and row['state']=='done' and row.get('focus'):
            cycle = row.get('cycle',1)
            is_focus = row['label']=='Foco'
            duration = (900 if cycle%4==0 else 300) if is_focus else 1500
            label = 'Pausa longa' if is_focus and cycle%4==0 else 'Pausa' if is_focus else 'Foco'
            self.rows.remove(row)
            self.start(duration,label,True,row.get('sound',False),cycle if is_focus else cycle+1)
        self.save()

    def tick(self):
        finished=[]
        for r in self.rows:
            if r['state']=='running' and self.remaining(r)==0:
                r.update(state='done',remaining=0)
            if r['state']=='done' and not r.get('notified'):
                r['notified']=True; finished.append(dict(r))
        if finished: self.save()
        return finished

    def finish_at(self, row):
        if row["state"] != "running":
            return 0
        if row.get("boot") == self.boot:
            return self.wall() + row["elapsedDeadline"] - self.elapsed()
        return row["deadline"]

    def snapshot(self):
        return [dict(r,remaining=self.remaining(r),finishAt=self.finish_at(r)) for r in self.rows]

    def current(self):
        rows=self.snapshot()
        return next((r for r in rows if r['id']==self.selected),rows[-1] if rows else {})
