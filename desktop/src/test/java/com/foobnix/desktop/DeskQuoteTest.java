package com.foobnix.desktop;

import com.foobnix.trilium.DeskQuote;

import org.junit.Test;

import java.io.File;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;

/** The quote's keys are made as TriliumQuoteDialog makes them on the phone. */
public class DeskQuoteTest {

    @Test public void pdfLocationAndChapter() throws Exception {
        final File dir = new File(System.getProperty("librera.desktop.fixtures", "build/fixtures"));
        final DeskQuote.Selection s = new DeskQuote.Selection();
        s.path = new File(dir, "cytaty-testowe.pdf").getAbsolutePath();
        s.page = 3;
        s.rects = "0.0953,0.2883,0.8494,0.3068";
        s.text = "x";
        final DeskQuote.Quote q = DeskQuote.prepare(s, Arrays.asList(
                new DeskQuote.Toc(2, "Rozdział pierwszy"), new DeskQuote.Toc(4, "Rozdział drugi"), new DeskQuote.Toc(9, "Dalej")));
        assertEquals("page:4:0.0953,0.2883,0.8494,0.3068", q.locKey);
        assertEquals("PDF, strona 4", q.location);
        assertEquals("toc:1:Rozdział drugi", q.chapterKey);
        assertEquals("02. Rozdział drugi", q.chapterTitle);
        // before the first entry of the contents: no chapter, the quote goes under the book
        s.page = 0;
        final DeskQuote.Quote early = DeskQuote.prepare(s, Arrays.asList(new DeskQuote.Toc(2, "Rozdział pierwszy")));
        assertEquals("", early.chapterKey);
    }
}
