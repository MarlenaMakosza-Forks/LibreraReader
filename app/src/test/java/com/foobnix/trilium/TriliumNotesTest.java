package com.foobnix.trilium;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class TriliumNotesTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void idsAreStableValidAndApart() {
        final String a = TriliumNotes.quoteId("parent", "pdf:abc", "page:3:0.1,0.2,0.3,0.4");
        assertEquals(a, TriliumNotes.quoteId("parent", "pdf:abc", "page:3:0.1,0.2,0.3,0.4"));
        assertTrue(a.matches("[A-Za-z0-9_]{4,128}"));
        // the same words at another place are another quote
        assertNotEquals(a, TriliumNotes.quoteId("parent", "pdf:abc", "page:7:0.1,0.2,0.3,0.4"));
        assertNotEquals(a, TriliumNotes.quoteId("other", "pdf:abc", "page:3:0.1,0.2,0.3,0.4"));
        // parts cannot run into each other
        assertNotEquals(TriliumNotes.id("ab", "c"), TriliumNotes.id("a", "bc"));
        assertEquals(TriliumNotes.categoryId("p", "Inżynieria "), TriliumNotes.categoryId("p", "inżynieria"));
        assertNotEquals(TriliumNotes.retryId(a, 1), a);
        assertEquals(TriliumNotes.retryId(a, 0), a);
    }

    @Test public void htmlIsEscaped() {
        final String html = TriliumNotes.quoteHtml("<script>alert('x')</script> & „zażółć”", "Mój\nkomentarz <b>",
                "Tytuł — Autor", "01. Rozdział", "PDF, strona 3", "2026-12-28 12:00");
        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("<b>"));
        assertTrue(html.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; „zażółć”"));
        assertTrue(html.startsWith("<blockquote><p>"));
        assertTrue(html.contains("Mój<br>komentarz &lt;b&gt;"));
        assertTrue(html.contains("Lokalizacja: PDF, strona 3"));
        // no comment, no comment paragraph
        assertFalse(TriliumNotes.quoteHtml("a", "  ", "s", "", "l", "d").contains("Komentarz"));
    }

    @Test public void titles() {
        assertEquals("Złożoność a krótkie funkcje", TriliumNotes.title("Złożoność a krótkie funkcje", "cytat"));
        assertEquals("cytat", TriliumNotes.title("  ", "cytat"));
        final String longOne = TriliumNotes.title("", "Ala ma kota a kot ma Alę i jeszcze wiele innych słów które się nie mieszczą");
        assertTrue(longOne.endsWith("…"));
        assertTrue(longOne.length() <= 61);
        assertEquals("02. The Nature of Complexity", TriliumNotes.chapterTitle(1, " The Nature of Complexity"));
        assertEquals("A Philosophy of Software Design — John Ousterhout",
                TriliumNotes.bookTitle("A Philosophy of Software Design", "John Ousterhout"));
        assertEquals("Bez autora", TriliumNotes.bookTitle("Bez autora", ""));
    }

    @Test public void storeSurvivesARestartInOrder() throws Exception {
        final File dir = tmp.newFolder();
        TriliumStore store = new TriliumStore(dir);
        for (int i = 0; i < 5; i++) {
            final JSONObject op = new JSONObject();
            op.put("opId", "op" + i);
            store.enqueue(op);
        }
        store = new TriliumStore(dir); // as after the app was killed
        final List<JSONObject> pending = store.pending();
        assertEquals(5, pending.size());
        for (int i = 0; i < 5; i++) {
            assertEquals("op" + i, pending.get(i).getString("opId"));
        }
        store.remove(pending.get(0));
        assertEquals(4, new TriliumStore(dir).pending().size());
        store.merge("books", "k", new JSONObject().put("a", 1));
        store.merge("books", "k", new JSONObject().put("b", 2));
        final JSONObject rec = new TriliumStore(dir).get("books", "k");
        assertEquals(1, rec.getInt("a"));
        assertEquals(2, rec.getInt("b"));
    }

    @Test public void bookKeys() throws Exception {
        final File epub = tmp.newFile("a.epub");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(epub))) {
            z.putNextEntry(new ZipEntry("mimetype"));
            z.write("application/epub+zip".getBytes(StandardCharsets.US_ASCII));
            z.putNextEntry(new ZipEntry("META-INF/container.xml"));
            z.write(("<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">"
                    + "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
                    .getBytes(StandardCharsets.UTF_8));
            z.putNextEntry(new ZipEntry("OEBPS/content.opf"));
            z.write(("<?xml version=\"1.0\"?><package xmlns=\"http://www.idpf.org/2007/opf\" unique-identifier=\"uid\" version=\"3.0\">"
                    + "<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"isbn\">978-0</dc:identifier>"
                    + "<dc:identifier id=\"uid\">urn:uuid:1234</dc:identifier><dc:title>T</dc:title></metadata></package>")
                    .getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("epub:urn:uuid:1234", TriliumBookId.of(epub));
        // renamed or moved, the same edition
        final File moved = new File(tmp.newFolder(), "inna nazwa.epub");
        assertTrue(epub.renameTo(moved));
        assertEquals("epub:urn:uuid:1234", TriliumBookId.of(moved));

        final File pdf = tmp.newFile("b.pdf");
        try (FileOutputStream o = new FileOutputStream(pdf)) {
            o.write("%PDF-1.4\n1 0 obj<<>>endobj\ntrailer\n<< /Size 2 /ID [<AABBCCDDEEFF0011> <0011223344556677>] >>\n%%EOF\n"
                    .getBytes(StandardCharsets.ISO_8859_1));
        }
        assertEquals("pdf:aabbccddeeff0011", TriliumBookId.of(pdf));
        // saved again with an incremental update: the first ID stays
        try (FileOutputStream o = new FileOutputStream(pdf, true)) {
            o.write("2 0 obj<<>>endobj\ntrailer\n<< /Size 3 /Prev 9 /ID [<AABBCCDDEEFF0011> <9999999999999999>] >>\n%%EOF\n"
                    .getBytes(StandardCharsets.ISO_8859_1));
        }
        assertEquals("pdf:aabbccddeeff0011", TriliumBookId.of(pdf));

        final File txt = tmp.newFile("c.txt");
        try (FileOutputStream o = new FileOutputStream(txt)) {
            o.write("x".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(TriliumBookId.of(txt).startsWith("sha256:"));
    }
}
