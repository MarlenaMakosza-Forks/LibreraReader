#!/usr/bin/env python3
"""A longer test book for the desktop reader, as PDF (text layer, outline) and EPUB: Polish text,
five chapters of several pages, a sentence that comes back in each chapter, and a space in the
file name (opening from Dolphin). The small books of Builder/TestBook/trilium are made beside it.

    python3 desktop/scripts/make_fixtures.py <output folder>
"""
import os
import runpy
import sys
import zipfile

from reportlab.lib.pagesizes import A5
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen import canvas

HERE = os.path.dirname(os.path.abspath(__file__))
FONT = "/usr/share/fonts/TTF/DejaVuSans.ttf"
NAME = "Librera Desktop – książka testowa"
REPEATED = "Powtarzające się zdanie o żółwiu, który zawsze wraca."
TOPICS = ["Złożoność", "Prostota", "Głębokie moduły", "Komentarze", "Nazewnictwo"]


def chapter(n, topic):
    paras = []
    for i in range(1, 13):
        paras.append(
            "Akapit %d.%d o temacie „%s”. Zażółć gęślą jaźń: każda zmiana w kodzie dokłada małą "
            "zależność, a łączna złożoność rośnie po cichu, dopóki ktoś nie zatrzyma się i nie "
            "uprości modułu. Źródło, ślad i łódź są tu po to, by sprawdzić polskie znaki." % (n, i, topic))
        if i == 6:
            paras.append(REPEATED)
    return paras


CHAPTERS = [("Rozdział %d: %s" % (n, t), chapter(n, t)) for n, t in enumerate(TOPICS, 1)]


def wrap(c, text, width):
    words, line, out = text.split(), "", []
    for w in words:
        t = (line + " " + w).strip()
        if c.stringWidth(t, "DejaVu", 11) > width:
            out.append(line)
            line = w
        else:
            line = t
    if line:
        out.append(line)
    return out


def pdf(path):
    w, h = A5
    c = canvas.Canvas(path, pagesize=A5, invariant=1)
    c.setTitle("Książka testowa PDF")
    c.setAuthor("Zofia Wąsowicz")
    c.setFont("DejaVu", 18)
    c.drawString(40, h - 80, "Książka testowa PDF")
    c.showPage()
    for i, (title, paras) in enumerate(CHAPTERS):
        key = "ch%d" % i
        c.bookmarkPage(key)
        c.addOutlineEntry(title, key, level=0)
        y = h - 60
        c.setFont("DejaVu", 15)
        c.drawString(40, y, title)
        y -= 30
        for para in paras:
            lines = wrap(c, para, w - 80)
            if y - 16 * len(lines) < 50:
                c.showPage()
                y = h - 60
            c.setFont("DejaVu", 11)
            for l in lines:
                c.drawString(40, y, l)
                y -= 16
            y -= 10
        c.showPage()
    c.save()


def epub(path):
    with zipfile.ZipFile(path, "w") as z:
        z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        z.writestr("META-INF/container.xml",
                   '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
                   '<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>'
                   '</rootfiles></container>')
        items, spine, nav = [], [], []
        for i, (title, paras) in enumerate(CHAPTERS, 1):
            body = "".join("<p>%s</p>" % p for p in paras)
            z.writestr("OEBPS/ch%d.xhtml" % i,
                       '<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head>'
                       '<title>%s</title></head><body><h1>%s</h1>%s</body></html>' % (title, title, body))
            items.append('<item id="ch%d" href="ch%d.xhtml" media-type="application/xhtml+xml"/>' % (i, i))
            spine.append('<itemref idref="ch%d"/>' % i)
            nav.append('<navPoint id="n%d" playOrder="%d"><navLabel><text>%s</text></navLabel>'
                       '<content src="ch%d.xhtml"/></navPoint>' % (i, i, title, i))
        z.writestr("OEBPS/toc.ncx",
                   '<?xml version="1.0" encoding="utf-8"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">'
                   '<head><meta name="dtb:uid" content="urn:uuid:librera-desktop-test"/></head><docTitle><text>Książka testowa EPUB'
                   '</text></docTitle><navMap>%s</navMap></ncx>' % "".join(nav))
        z.writestr("OEBPS/content.opf",
                   '<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" unique-identifier="uid" version="2.0">'
                   '<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">urn:uuid:librera-desktop-test</dc:identifier>'
                   '<dc:title>Książka testowa EPUB</dc:title><dc:creator>Zofia Wąsowicz</dc:creator><dc:language>pl</dc:language></metadata>'
                   '<manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>%s</manifest>'
                   '<spine toc="ncx">%s</spine></package>' % ("".join(items), "".join(spine)))


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    pdfmetrics.registerFont(TTFont("DejaVu", FONT))
    pdf(os.path.join(out, NAME + ".pdf"))
    epub(os.path.join(out, NAME + ".epub"))
    small = runpy.run_path(os.path.join(HERE, "../../Builder/TestBook/trilium/make_fixtures.py"))
    sys.argv = [sys.argv[0], out]
    small["main"]()


if __name__ == "__main__":
    main()
