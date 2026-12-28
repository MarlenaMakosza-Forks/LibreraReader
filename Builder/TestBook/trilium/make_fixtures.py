#!/usr/bin/env python3
"""Small books for testing "Add to Trilium": Polish text, two chapters, one sentence that comes back
in another place, and a book with neither an author nor a table of contents.

    python3 make_fixtures.py <output folder>
"""
import os
import sys
import zipfile

from reportlab.lib.pagesizes import A5
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen import canvas

FONT = "/usr/share/fonts/TTF/DejaVuSans.ttf"
REPEATED = "Powtarzające się zdanie o żółwiu, który zawsze wraca."

CH1 = [
    "Rozdział pierwszy: Złożoność",
    "Złożoność rośnie po cichu, gdy każda zmiana dokłada małą zależność.",
    REPEATED,
    "Krótkie funkcje nie gwarantują prostoty; liczy się głębokość modułu.",
]
CH2 = [
    "Rozdział drugi: Prostota",
    "Prostota to umiejętność ukrywania szczegółów za wąskim interfejsem.",
    REPEATED,
    "Gęślą jaźń: zażółć ten akapit, zanim przejdziesz dalej.",
]
SUMMARY = ["Podsumowanie", "Każdy rozdział kończy się podsumowaniem o tym samym tytule.",
           "Ten akapit nie był jeszcze eksportowany do Trilium."]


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


def page(c, lines, heading=None):
    w, h = A5
    y = h - 60
    if heading:
        c.setFont("DejaVu", 15)
        c.drawString(40, y, heading)
        y -= 30
    c.setFont("DejaVu", 11)
    for para in lines:
        for l in wrap(c, para, w - 80):
            c.drawString(40, y, l)
            y -= 16
        y -= 10
    c.showPage()


def pdf(path, title, author, outline):
    c = canvas.Canvas(path, pagesize=A5, invariant=0)
    c.setTitle(title)
    if author:
        c.setAuthor(author)
    page(c, ["Strona tytułowa, przed pierwszym rozdziałem.", "Zdanie bez rozdziału: tu nie ma spisu treści nad nami."], title)
    chapters = [CH1, SUMMARY, CH2, SUMMARY]
    for i, ch in enumerate(chapters):
        key = "ch%d" % i
        if outline:
            c.bookmarkPage(key)
            c.addOutlineEntry(ch[0], key, level=0 if ch is not SUMMARY else 1)
        page(c, ch[1:], ch[0])
    c.save()
    if not author:
        # ReportLab fills in "anonymous" and "untitled": a book with no metadata has neither
        from pypdf import PdfReader, PdfWriter
        w = PdfWriter(clone_from=PdfReader(path))
        w.add_metadata({"/Author": "", "/Title": ""})
        w.write(path)


def epub(path, title, author, uid, toc):
    chapters = [CH1, CH2]
    with zipfile.ZipFile(path, "w") as z:
        z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        z.writestr("META-INF/container.xml",
                   '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
                   '<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>'
                   '</rootfiles></container>')
        items, spine, navpoints = [], [], []
        for i, ch in enumerate(chapters, 1):
            body = "".join("<p>%s</p>" % p for p in ch[1:] + SUMMARY[1:])
            z.writestr("OEBPS/ch%d.xhtml" % i,
                       '<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>%s</title>'
                       '</head><body><h1>%s</h1>%s<h2>%s</h2></body></html>' % (ch[0], ch[0], body, SUMMARY[0]))
            items.append('<item id="ch%d" href="ch%d.xhtml" media-type="application/xhtml+xml"/>' % (i, i))
            spine.append('<itemref idref="ch%d"/>' % i)
            navpoints.append('<navPoint id="n%d" playOrder="%d"><navLabel><text>%s</text></navLabel><content src="ch%d.xhtml"/></navPoint>'
                             % (i, i, ch[0], i))
        if not toc:
            navpoints = []
        z.writestr("OEBPS/toc.ncx",
                   '<?xml version="1.0" encoding="utf-8"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">'
                   '<head><meta name="dtb:uid" content="%s"/></head><docTitle><text>%s</text></docTitle><navMap>%s</navMap></ncx>'
                   % (uid, title, "".join(navpoints)))
        creator = '<dc:creator>%s</dc:creator>' % author if author else ""
        z.writestr("OEBPS/content.opf",
                   '<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" unique-identifier="uid" version="2.0">'
                   '<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">%s</dc:identifier>'
                   '<dc:title>%s</dc:title>%s<dc:language>pl</dc:language></metadata>'
                   '<manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>%s</manifest>'
                   '<spine toc="ncx">%s</spine></package>' % (uid, title, creator, "".join(items), "".join(spine)))


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    pdfmetrics.registerFont(TTFont("DejaVu", FONT))
    pdf(os.path.join(out, "cytaty-testowe.pdf"), "Cytaty testowe PDF", "Anna Żółkiewska", True)
    pdf(os.path.join(out, "bez-autora-bez-spisu.pdf"), "", "", False)
    epub(os.path.join(out, "cytaty-testowe.epub"), "Cytaty testowe EPUB", "Łukasz Gęślak",
         "urn:uuid:5f2b7e0a-librera-trilium-test", True)
    epub(os.path.join(out, "bez-autora.epub"), "Bez autora i spisu", "", "urn:uuid:9d1c-librera-trilium-noauthor", False)


if __name__ == "__main__":
    main()
