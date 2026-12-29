package com.foobnix.desktop;

import org.junit.BeforeClass;
import org.junit.Test;

import java.awt.geom.Rectangle2D;
import java.io.File;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Selecting a paragraph in a real PDF and EPUB, and finding the same words after a new layout. */
public class EngineTest {

    static File dir;

    @BeforeClass public static void fixtures() {
        dir = new File(System.getProperty("librera.desktop.fixtures", "build/fixtures"));
        assertTrue("run desktop/scripts/make_fixtures.py build/fixtures", new File(dir, "cytaty-testowe.pdf").isFile());
    }

    /** The word index of the first word starting this text on the page. */
    static int find(final PageText pt, final String start) {
        for (int i = 0; i < pt.words.size(); i++) {
            if (pt.words.get(i).w.startsWith(start)) {
                return i;
            }
        }
        return -1;
    }

    @Test public void pdfParagraphSelection() throws Exception {
        try (BookDoc doc = BookDoc.open(new File(dir, "cytaty-testowe.pdf"))) {
            assertEquals(false, doc.reflowable);
            int page = -1, at = -1;
            for (int p = 0; p < doc.pageCount() && at < 0; p++) {
                at = find(doc.text(p), "Gęślą");
                page = p;
            }
            assertTrue("the paragraph is in the text layer", at >= 0);
            final PageText pt = doc.text(page);
            final int[] block = pt.blockOf(at);
            final String text = PageText.textOf(pt.range(block[0], block[1]));
            assertEquals("Gęślą jaźń: zażółć ten akapit, zanim przejdziesz dalej.", text);
            final List<Rectangle2D.Float> rects = PageText.mergeLines(pt.range(block[0], block[1]));
            assertEquals(1, rects.size());
            final Rectangle2D.Float r = rects.get(0);
            // on the page where the line is drawn: x 40pt of A5's 419.5pt, inside the page
            assertTrue(r.x > 0.08 && r.x < 0.11 && r.y > 0 && r.y + r.height < 1);
            // the point under the middle of the line is on these words, whatever the zoom
            assertEquals(at, pt.wordAt((float) r.getMinX() + 0.001f, (float) r.getCenterY()));
        }
    }

    @Test public void epubSelectionSurvivesLayout() throws Exception {
        try (BookDoc doc = BookDoc.open(new File(dir, "Librera Desktop – książka testowa.epub"))) {
            assertTrue(doc.reflowable);
            String cfi = null;
            String firstText = null;
            int firstAnchor = -1;
            final float[][] layouts = {{400, 600, 12}, {700, 500, 12}, {400, 600, 18}};
            for (float[] l : layouts) {
                doc.layout(l[0], l[1], l[2]);
                int page = -1, at = -1;
                for (int p = 0; p < doc.pageCount() && at < 0; p++) {
                    final PageText pt = doc.text(p);
                    for (int i = 0; i < pt.words.size(); i++) {
                        if (pt.words.get(i).w.equals("2.3") && pt.chapter == 1) {
                            at = i;
                            page = p;
                        }
                    }
                }
                assertTrue("paragraph 2.3 found at " + l[0], at >= 0);
                final PageText pt = doc.text(page);
                final int[] block = pt.blockOf(at);
                final List<PageText.Word> words = pt.range(block[0], block[1]);
                final String text = PageText.textOf(words);
                final String stripped = PageText.stripped(text);
                final String chapter = doc.chapterTextUpTo(page);
                final int start = words.get(0).at;
                assertEquals(stripped, chapter.substring(start, start + stripped.length()));
                int occurrence = 0;
                for (int i = chapter.indexOf(stripped); i >= 0 && i < start; i = chapter.indexOf(stripped, i + 1)) {
                    occurrence++;
                }
                final String c = EpubPackage.of(doc.file).cfi(pt.chapter, stripped, occurrence);
                assertNotNull(c);
                if (cfi == null) {
                    cfi = c;
                    firstText = text;
                    firstAnchor = start;
                } else {
                    assertEquals("the same words at another layout", firstText, text);
                    assertEquals("the same anchor", firstAnchor, start);
                    assertEquals("the same CFI", cfi, c);
                }
                assertEquals(page, doc.pageOf(1, start));
            }
            assertTrue(cfi, cfi.startsWith("epubcfi(/6/4[ch2]!/4/"));
            System.out.println("CFI " + cfi + " for " + firstText);
        }
    }

    /** pt as libmupdf_librera makes it, and the page found by it after the book is laid out anew. */
    @Test public void pageTextFindsThePageAfterRelayout() throws Exception {
        assertEquals("Ala ma", BookDoc.bookmarkText("  Ala\n ma   kota", 8)); // a word cut at the limit is dropped
        assertEquals("Ala ma kota", BookDoc.bookmarkText("  Ala\n ma   kota", 128));
        try (BookDoc doc = BookDoc.open(new File(dir, "Librera Desktop – książka testowa.epub"))) {
            doc.layout(400, 600, 12);
            final int page = 7;
            final String pt = doc.bookmarkText(page);
            assertTrue(pt, pt.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 128 && pt.length() > 20);
            final float p = (page + 1f) / doc.pageCount();
            final String firstWords = PageText.stripped(pt);

            doc.layout(600, 500, 16);
            final int estimate = LibreraFolder.pageOf(p, doc.pageCount());
            final int found = doc.findBookmarkPage(estimate + 1, pt, null, 10) - 1;
            assertTrue("found " + found, found >= 0);
            final StringBuilder there = new StringBuilder();
            for (int q = found; q <= Math.min(found + 1, doc.pageCount() - 1); q++) {
                there.append(PageText.stripped(PageText.textOf(doc.text(q).words)));
            }
            assertTrue("the page found holds the text the other layout had", there.toString()
                    .contains(firstWords.substring(0, Math.min(40, firstWords.length()))));
        }
    }

    /** A mark the phone made (MuPDF engine: text, percentage and page text) is found on its words here. */
    @Test public void phoneMarkIsFoundInAnotherLayout() throws Exception {
        try (BookDoc doc = BookDoc.open(new File(dir, "Librera Desktop – książka testowa.epub"))) {
            doc.layout(380, 560, 13); // the phone's layout
            int page = -1, at = -1;
            for (int p = 0; p < doc.pageCount() && at < 0; p++) {
                at = find(doc.text(p), "3.5");
                page = p;
            }
            final PageText pt = doc.text(page);
            final int[] block = pt.blockOf(at);
            final String text = PageText.textOf(pt.range(block[0], block[1]));
            final org.json.JSONObject mark = new org.json.JSONObject();
            mark.put("path", "internal-storage:/Books/" + doc.file.getName());
            mark.put("t", 5);
            mark.put("text", text);
            mark.put("p", (page + 1f) / doc.pageCount());
            mark.put("pt", doc.bookmarkText(page));

            doc.layout(700, 500, 18); // the desktop's
            final ReaderView view = new ReaderView(doc, new org.json.JSONObject(), false, new ReaderView.Listener() {
                @Override public void positionChanged() {
                }

                @Override public void marksChanged() {
                }

                @Override public void addToTrilium(com.foobnix.trilium.DeskQuote.Selection s) {
                }

                @Override public void searchFor(String text) {
                }
            });
            view.resolve(mark);
            assertTrue(mark.toString(), mark.optInt("from", -1) >= 0);
            final int there = doc.pageOf(mark.optInt("chapter"), mark.optInt("from"));
            final int[] w = doc.text(there).wordsIn(mark.optInt("from"), mark.optInt("to"));
            assertTrue(PageText.textOf(doc.text(there).range(w[0], w[1])).startsWith("Akapit 3.5"));
        }
    }

    @Test public void outlineAndSearch() throws Exception {
        try (BookDoc doc = BookDoc.open(new File(dir, "Librera Desktop – książka testowa.pdf"))) {
            final List<BookDoc.TocItem> toc = doc.outline();
            assertEquals(5, toc.size());
            assertEquals("Rozdział 2: Prostota", toc.get(1).title);
            assertTrue(toc.get(1).page > toc.get(0).page);
            final List<BookDoc.Hit> hits = doc.search("żółwiu", () -> false);
            assertEquals(5, hits.size());
        }
    }
}
