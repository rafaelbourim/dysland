"""Isolated preview for the original Luma assistant formatter, not a provider."""
import argparse
import base64
import re
import sys

from PySide6.QtCore import QUrl
from PySide6.QtGui import QImage, QTextDocument
from PySide6.QtWidgets import QApplication, QLabel, QPlainTextEdit, QTextBrowser, QSplitter, QVBoxLayout, QWidget
from ui.message_markup import render_message

DEMO = r"""# Luma · conversa de ensaio
**Geometria:** a hipotenusa satisfaz \(c=\sqrt{a^2+b^2}\).
Uma fração: \(\frac{a}{b}\).

| Expressão | Leitura |
|---|---|
| x² | x ao quadrado |

[Referência de ensaio](https://example.org/). Nenhum link é aberto.
"""
MAX_SOURCE=16000

def compose(source:str)->str:
    return render_message(source[:MAX_SOURCE])["html"]

class LocalDocument(QTextDocument):
    def loadResource(self,kind,name:QUrl):
        # Block the default path resolution at document level.
        s=name.toString()
        prefix="data:image/svg+xml;base64,"
        if kind!=int(QTextDocument.ResourceType.ImageResource) or not s.startswith(prefix) or len(s)>256_000:
            return None
        try:
            return QImage.fromData(base64.b64decode(s[len(prefix):],validate=True),"SVG")
        except ValueError:
            return None

class LocalBrowser(QTextBrowser):
    def __init__(self):
        super().__init__()
        self.setOpenLinks(False)
        self.setOpenExternalLinks(False)
        self.setDocument(LocalDocument(self))
    def loadResource(self,kind,name:QUrl):
        return self.document().loadResource(kind,name)

class Window(QWidget):
    def __init__(self):
        super().__init__()
        self.setWindowTitle("Luma · visualizador da conversa (sem agente)")
        self.resize(770,530)
        self.entry=QPlainTextEdit(DEMO);self.rendered=LocalBrowser()
        layout=QVBoxLayout(self)
        layout.addWidget(QLabel("Composição local · nenhum provedor, envio ou histórico ativo"))
        pane=QSplitter();pane.addWidget(self.entry);pane.addWidget(self.rendered)
        layout.addWidget(pane)
        self.entry.textChanged.connect(self.render)
        self.render()
    def render(self):
        self.rendered.setHtml(compose(self.entry.toPlainText()))

def main():
    args=argparse.ArgumentParser(description=__doc__)
    args.add_argument("--smoke",action="store_true")
    a=args.parse_args()
    app=QApplication([])
    w=Window();w.show();app.processEvents()
    if a.smoke:
        test=r'''**negrito** \(\frac{1}{2}\) <img src="file:///no"> ![x](https://example.org/image) [local](file:///no) [a](https://example.org/)'''
        w.entry.setPlainText(test);app.processEvents()
        html=compose(test)
        assert "<b>negrito</b>" in html and "&lt;img" in html
        assert "file:///" not in html.replace("&lt;img src=&quot;file:///no&quot;&gt;","")
        assert "imagem não carregada" in html and 'href="https://example.org/"' in html
        assert "https://example.org/image" not in html
        assert not w.rendered.openExternalLinks() and not w.rendered.openLinks()
        assert w.rendered.loadResource(int(QTextDocument.ResourceType.ImageResource),QUrl("https://example.org/")) is None
        assert "negrito" in w.rendered.toPlainText()
        assert "<table" in compose(DEMO)
        math=re.search(r'<img src="([^"]+)',html)
        assert math and not w.rendered.loadResource(int(QTextDocument.ResourceType.ImageResource),QUrl(math[1])).isNull()
        print("Qt offscreen: original Markdown/math rendering, inert links and image/file blocking OK")
        w.close()
        return 0
    return app.exec()

if __name__=="__main__":
    sys.exit(main())
