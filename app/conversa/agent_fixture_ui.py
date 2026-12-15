"""Explicit local fixture with a real submission lifecycle and the original renderer."""
import argparse
from html import escape
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from threading import Thread
import json
import sys
from PySide6.QtCore import QTimer,Qt,Signal
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication,QLabel,QPlainTextEdit,QPushButton,QHBoxLayout,QVBoxLayout,QWidget
from agent_preview import LocalBrowser,compose
from agent_text import Conversation,LocalTextTransport

class Fixture(BaseHTTPRequestHandler):
    def log_message(self,*_):pass
    def do_POST(self):
        try:
            n=int(self.headers["Content-Length"])
            if self.path!="/fixture/text" or not 0<n<66_000:raise ValueError
            msg=json.loads(self.rfile.read(n))
            if set(msg)!={"id","text"} or type(msg["text"]) is not str:raise ValueError
        except (KeyError,TypeError,ValueError):
            self.send_error(400);return
        body=json.dumps({"id":msg["id"],"text":"**Resposta da bancada:** mensagem recebida em loopback. Nenhum modelo foi acessado."}).encode()
        self.send_response(200);self.send_header("Content-Type","application/json");self.end_headers();self.wfile.write(body)

class Entry(QPlainTextEdit):
    submitted=Signal()
    def keyPressEvent(self,event):
        if event.key() in (Qt.Key.Key_Enter,Qt.Key.Key_Return) and not event.modifiers() & Qt.KeyboardModifier.ShiftModifier:
            self.submitted.emit();event.accept()
        else:super().keyPressEvent(event)

class Window(QWidget):
    def __init__(self,conversation):
        super().__init__()
        self.c=conversation
        self.setWindowTitle("Luma · conversa de bancada")
        self.resize(680,400)
        layout=QVBoxLayout(self)
        layout.addWidget(QLabel("Somente fixture local · sem IA, credenciais, histórico ou ferramentas"))
        self.rendered=LocalBrowser();layout.addWidget(self.rendered)
        self.entry=Entry();layout.addWidget(self.entry)
        self.entry.setPlaceholderText("Digite uma mensagem de teste…")
        self.entry.setMaximumHeight(90)
        bar=QHBoxLayout();layout.addLayout(bar)
        self.status=QLabel("");self.send=QPushButton("Enviar à fixture");self.cancel=QPushButton("Cancelar")
        bar.addWidget(self.status);bar.addWidget(self.send);bar.addWidget(self.cancel)
        self.send.clicked.connect(self.submit);self.entry.submitted.connect(self.submit)
        self.cancel.clicked.connect(self.cancel_pending)
        self.poller=QTimer(self,interval=25);self.poller.timeout.connect(self.poll);self.poller.start()
        self.refresh()
    def submit(self):
        if self.c.submit(self.entry.toPlainText()):
            self.entry.clear();self.refresh()
    def cancel_pending(self):
        if self.c.cancel():self.refresh()
    def poll(self):
        if self.c.poll():self.refresh()
    def refresh(self):
        self.status.setText(self.c.status)
        self.rendered.setHtml("".join("<p><b>Você</b></p><p>"+escape(text).replace("\n","<br>")+"</p>"
               if role=="user" else "<p><b>Fixture</b></p>"+compose(text) for role,text in self.c.messages))

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--smoke",action="store_true")
    a=parser.parse_args()
    app=QApplication([])
    with ThreadingHTTPServer(("127.0.0.1",0),Fixture) as server:
        thread=Thread(target=server.serve_forever,daemon=True);thread.start()
        c=Conversation(LocalTextTransport(server.server_port));w=Window(c);w.show()
        try:
            if not a.smoke:return app.exec()
            QTest.qWait(20);w.entry.setPlainText(" ");QTest.keyClick(w.entry,Qt.Key.Key_Return)
            assert w.entry.toPlainText()==" " and not c.messages
            w.entry.setPlainText("teste <b>literal</b>")
            QTest.keyClick(w.entry,Qt.Key.Key_Return)
            assert not w.entry.toPlainText() and c.messages[0][0]=="user"
            for _ in range(50):
                QTest.qWait(20)
                if len(c.messages)==2:break
            assert len(c.messages)==2
            shown=w.rendered.toPlainText()
            assert "<b>literal</b>" in shown and "Resposta da bancada" in shown
            print("Qt: Entrada real pelo Enter, rascunho só limpa ao admitir, resposta local renderizada.")
            return 0
        finally:
            w.close();c.close();server.shutdown();thread.join(2)

if __name__=="__main__":sys.exit(main())
