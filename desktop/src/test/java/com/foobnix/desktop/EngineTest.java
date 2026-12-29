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
