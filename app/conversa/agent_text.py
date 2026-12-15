"""Local-only text contract; no provider, tools, files, credentials or URL input."""
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPConnection
from threading import Event
import json
import uuid

LIMIT=16_000
MAX_RESPONSE=96_000

class LocalTextTransport:
    def __init__(self, port:int):
        if type(port) is not int or not 1<=port<=65535:
            raise ValueError("Porta local inválida.")
        self._port=port

    def answer(self, ident, text, cancelled):
        if cancelled.is_set():
            return None
        raw=json.dumps({"id":ident,"text":text},ensure_ascii=False).encode("utf-8")
        # Literal socket address and fixed route, direct HTTP with no redirects.
        with _close_connection(self._port) as conn:
            conn.request("POST","/fixture/text",raw,{"Content-Type":"application/json"})
            response=conn.getresponse()
            if response.status!=200 or response.headers.get_content_type()!="application/json":
                raise ValueError("Resposta local inválida.")
            raw=response.read(MAX_RESPONSE+1)
            if len(raw)>MAX_RESPONSE:
                raise ValueError("Resposta local grande demais.")
            item=json.loads(raw)
            if not isinstance(item,dict) or set(item)!={"id","text"} or item["id"]!=ident or type(item["text"]) is not str or len(item["text"])>LIMIT:
                raise ValueError("Resposta local inválida.")
            return None if cancelled.is_set() else item["text"]

class _close_connection:
    def __init__(self,port):
        self.conn=HTTPConnection("127.0.0.1",port,timeout=2.5)
    def __enter__(self):
        return self.conn
    def __exit__(self,*_):
        self.conn.close()

class Conversation:
    """Run submit/cancel/poll on the owning thread. Worker only calls transport."""
    def __init__(self,transport):
        self._transport=transport
        self._executor=ThreadPoolExecutor(max_workers=1,thread_name_prefix="luma-text-fixture")
        self._pending=None
        self._closed=False
        self.messages=[]
        self.status="Pronto · apenas fixture local"

    @property
    def pending(self):
        return self._pending is not None

    @property
    def cancelling(self):
        return bool(self._pending and self._pending[0].is_set())

    def submit(self,text):
        if self._closed or self._pending is not None or type(text) is not str:
            return False
        text=text.strip()
        if not text or len(text)>LIMIT or len(self.messages)>=200:
            return False
        ident=uuid.uuid4().hex
        cancelled=Event()
        future=self._executor.submit(self._transport.answer,ident,text,cancelled)
        self._pending=(cancelled,future)
        self.messages.append(("user",text))
        self.status="Enviando à fixture local"
        return True

    def cancel(self):
        if self._pending is None or self._pending[0].is_set():
            return False
        self._pending[0].set()
        self._pending[1].cancel()
        self.status="Cancelado · aguardando a conexão liberar"
        return True

    def poll(self):
        if self._pending is None:
            return False
        cancelled,future=self._pending
        if not future.done():
            return False
        self._pending=None
        if cancelled.is_set():
            self.status="Cancelado · nenhuma resposta incorporada"
            return True
        try:
            text=future.result()
        except Exception:
            self.status="Falha na fixture · sem reenvio"
            return True
        if text is not None:
            self.messages.append(("assistant",text))
        self.status="Pronto · apenas fixture local"
        return True

    def close(self):
        self._closed=True
        self.cancel()
        self._executor.shutdown(wait=True,cancel_futures=True)
        self._pending=None
