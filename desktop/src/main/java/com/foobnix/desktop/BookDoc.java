package com.foobnix.desktop;

import com.artifex.mupdf.fitz.ColorSpace;
import com.artifex.mupdf.fitz.Document;
import com.artifex.mupdf.fitz.DrawDevice;
import com.artifex.mupdf.fitz.Location;
import com.artifex.mupdf.fitz.Matrix;
import com.artifex.mupdf.fitz.Outline;
import com.artifex.mupdf.fitz.Page;
import com.artifex.mupdf.fitz.Pixmap;
import com.artifex.mupdf.fitz.Quad;
import com.artifex.mupdf.fitz.Rect;
import com.artifex.mupdf.fitz.StructuredText;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * One open book in MuPDF - the engine the Android app reads PDF and EPUB with, built from the same
 * tree. Every call into MuPDF runs on one thread of its own: a layout must never run beside a
 * render of the same document.
 */
public final class BookDoc implements AutoCloseable {

    public static final class TocItem {
        public final String title;
        public final int level;
        /** 1-based, as the Android outline's targetPage; 0 when it points nowhere. */
        public int page;
        final Outline outline;

        TocItem(String title, int level, Outline outline) {
            this.title = title;
            this.level = level;
            this.outline = outline;
        }
    }

    public static final class Hit {
        public final int page;
        public final List<Rectangle2D.Float> rects;

        Hit(int page, List<Rectangle2D.Float> rects) {
            this.page = page;
            this.rects = rects;
        }
    }

    public final File file;
    public final boolean reflowable;
    private final ExecutorService engine;
    private Document doc;
    private int pages;
    private Rect[] bounds;
    private final Map<Integer, PageText> texts = new HashMap<Integer, PageText>();
    /** Changes with every layout: what was worked out for an older one is no good. */
    private volatile int generation;
    public float layoutW, layoutH, em;

    /**
     * The stylesheet a reflowable book is laid out with, as BookCSS.generatedCss makes it on the
     * phone: Librera's base stylesheet and the reader's rules. Librera's MuPDF drops MuPDF's own
     * default stylesheet and always expects this one.
     */
    static String css() {
        String base = "";
        try (java.io.InputStream in = BookDoc.class.getResourceAsStream("/desktop/app-Librera-Tables.css")) {
            base = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
        return base + "documentStyle1{}"
                + "@page {margin-top:0.8em !important;margin-right:1.2em !important;margin-bottom:0.6em !important;margin-left:1.2em !important;}"
                + "body, div, p, span{font-size:medium !important;text-indent:1em !important;text-align:justify;}"
                + "body, div, p{line-height:1.3em !important;}"
                + "h1, h2, h3, h4, h5, h6{text-indent:0 !important;text-align:left;}";
    }

    private static boolean styled;

    private BookDoc(final File file) throws Exception {
        this.file = file;
        engine = Executors.newSingleThreadExecutor(r -> {
            final Thread t = new Thread(r, "mupdf " + file.getName());
            t.setDaemon(true);
            return t;
        });
        reflowable = call(() -> {
            synchronized (BookDoc.class) {
                if (!styled) {
                    com.artifex.mupdf.fitz.Context.setUserCSS(css());
                    com.artifex.mupdf.fitz.Context.useDocumentCSS(true);
                    styled = true;
                }
            }
            doc = Document.openDocument(file.getAbsolutePath());
            if (doc.needsPassword()) {
                throw new IllegalStateException("Książka jest zabezpieczona hasłem");
            }
            return doc.isReflowable();
        });
        if (!reflowable) {
            call(() -> {
                measure();
                return null;
            });
        }
    }

    public static BookDoc open(final File file) throws Exception {
        return new BookDoc(file);
    }

    public <T> T call(final Callable<T> job) throws Exception {
        final Future<T> f = engine.submit(job);
        try {
            return f.get();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }

    public <T> Future<T> submit(final Callable<T> job) {
        return engine.submit(job);
    }

    private void measure() {
        pages = doc.countPages();
        bounds = new Rect[pages];
        for (int i = 0; i < pages; i++) {
            final Page p = doc.loadPage(i);
            bounds[i] = p.getBounds();
            p.destroy();
        }
        texts.clear();
        generation++;
    }

    /** Lays a reflowable book out again: page size in points and the font size. */
    public void layout(final float w, final float h, final float em) throws Exception {
        call(() -> {
            if (w == layoutW && h == layoutH && em == this.em && bounds != null) {
                return null;
            }
            layoutW = w;
            layoutH = h;
            this.em = em;
            doc.layout(w, h, em);
            measure();
            return null;
        });
    }

    public int generation() {
        return generation;
    }

    public int pageCount() {
        return pages;
    }

    public Rect bounds(final int page) {
        return bounds[page];
    }

    public String meta(final String key) {
        try {
            return call(() -> {
                final String v = doc.getMetaData(key);
                return v == null ? "" : v.trim();
            });
        } catch (Exception e) {
            return "";
        }
    }

    /** The page drawn at this scale (pixels per point), on white, or in the night colours. */
    public BufferedImage render(final int page, final float scale, final boolean night) throws Exception {
        return call(() -> {
            final Page p = doc.loadPage(page);
            try {
                final Matrix ctm = new Matrix(scale);
                final Rect r = new Rect(p.getBounds()).transform(ctm);
                final Pixmap pix = new Pixmap(ColorSpace.DeviceBGR, (int) Math.floor(r.x0), (int) Math.floor(r.y0),
                        Math.max(1, (int) Math.ceil(r.x1 - r.x0)), Math.max(1, (int) Math.ceil(r.y1 - r.y0)), true);
                pix.clear(255);
                final DrawDevice dev = new DrawDevice(pix);
                p.run(dev, ctm, null);
                dev.close();
                dev.destroy();
                if (night) {
                    pix.tint(0xC8C8C8, 0x3A3A3A); // Librera's night text and background
                }
                final BufferedImage img = new BufferedImage(pix.getWidth(), pix.getHeight(), BufferedImage.TYPE_INT_ARGB);
                img.setRGB(0, 0, pix.getWidth(), pix.getHeight(), pix.getPixels(), 0, pix.getWidth());
                pix.destroy();
                return img;
            } finally {
                p.destroy();
            }
        });
    }

    /** The page's words; for a reflowable book with their offsets in the chapter's text. */
    public PageText text(final int page) throws Exception {
        return call(() -> textNow(page));
    }

    private PageText textNow(final int page) {
        PageText pt = texts.get(page);
        if (pt != null) {
            return pt;
        }
        final Page p = doc.loadPage(page);
        try {
            final StructuredText st = p.toStructuredText(null);
            pt = PageText.of(st, p.getBounds());
            st.destroy();
        } finally {
            p.destroy();
        }
        if (reflowable) {
            final Location loc = doc.locationFromPageNumber(page);
            pt.chapter = loc.chapter;
            pt.chapterStart = loc.page == 0 ? 0 : textNow(page - 1).chapterStart + textNow(page - 1).strippedLength;
            int at = pt.chapterStart;
            for (PageText.Word w : pt.words) {
                w.at = at;
                at += PageText.stripped(w.w).length();
            }
        }
        texts.put(page, pt);
        return pt;
    }

    static final int BOOKMARK_TEXT_SIZE = 128, BOOKMARK_NEEDLE_SIZE = 64, BOOKMARK_NEEDLE_MIN = 8;

    /**
     * The page's text as the phone keeps it beside a position, a bookmark or a mark ("pt"):
     * libmupdf_librera's getBookmarkTextInternal - the dehyphenated text, white space collapsed,
     * under 128 bytes of UTF-8, a word cut by the limit dropped. The same page gives the same pt
     * on both, so each finds the other's places.
     */
    public String bookmarkText(final int page) {
        try {
            return call(() -> bookmarkText(pageText(page), BOOKMARK_TEXT_SIZE));
        } catch (Exception e) {
            return "";
        }
    }

    private String pageText(final int page) {
        final Page p = doc.loadPage(page);
        try {
            final StructuredText st = p.toStructuredText("dehyphenate");
            final String s = st.asText();
            st.destroy();
            return s == null ? "" : s;
        } finally {
            p.destroy();
        }
    }

    /** bookmark_text: white space runs collapsed, at most size-1 bytes, a word cut there dropped. */
    static String bookmarkText(final String src, final int size) {
        final StringBuilder out = new StringBuilder();
        int bytes = 0, lastSpace = -1;
        boolean space = false;
        for (int i = 0; i < src.length(); ) {
            final int c = src.codePointAt(i);
            i += Character.charCount(c);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                space = out.length() > 0;
                continue;
            }
            final int len = new String(Character.toChars(c)).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (bytes + (space ? 1 : 0) + len >= size) {
                if (!space && lastSpace > 0) {
                    out.setLength(lastSpace);
                }
                break;
            }
            if (space) {
                lastSpace = out.length();
                out.append(' ');
                bytes++;
                space = false;
            }
            out.appendCodePoint(c);
            bytes += len;
        }
        return out.toString();
    }

    /**
     * findBookmarkPageInternal: from the page a percentage points at (1-based), the nearest page
     * within range whose text holds text1, else the nearest holding text2; -1 when neither.
     */
    public int findBookmarkPage(final int page1, final String text1, final String text2, final int range) {
        final String n1 = needle(text1), n2 = needle(text2);
        if (n1.isEmpty() && n2.isEmpty()) {
            return -1;
        }
        try {
            return call(() -> {
                int found1 = -1, found2 = -1;
                for (int i = 0; i <= 2 * range && found1 == -1 && (!n1.isEmpty() || found2 == -1); i++) {
                    final int page = i % 2 == 1 ? page1 + (i + 1) / 2 : page1 - i / 2;
                    if (page < 1 || page > pages) {
                        continue;
                    }
                    final String hay = lower(bookmarkText(pageText(page - 1), Integer.MAX_VALUE));
                    if (!n1.isEmpty() && hay.contains(n1)) {
                        found1 = page;
                    } else if (!n2.isEmpty() && found2 == -1 && hay.contains(n2)) {
                        found2 = page;
                    }
                }
                return found1 != -1 ? found1 : found2;
            });
        } catch (Exception e) {
            return -1;
        }
    }

    private static String needle(final String text) {
        if (text == null) {
            return "";
        }
        final String n = bookmarkText(text, BOOKMARK_NEEDLE_SIZE);
        return n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < BOOKMARK_NEEDLE_MIN ? "" : lower(n);
    }

    private static String lower(final String s) {
        return s.toLowerCase(java.util.Locale.ROOT);
    }

    /** The chapter's text without white space up to the end of this page (EPUB anchors). */
    public String chapterTextUpTo(final int page) throws Exception {
        return call(() -> {
            final PageText last = textNow(page);
            final List<Integer> inChapter = new ArrayList<Integer>();
            for (int p = page; p >= 0 && textNow(p).chapter == last.chapter; p--) {
                inChapter.add(0, p);
                if (textNow(p).chapterStart == 0) {
                    break;
                }
            }
            final StringBuilder out = new StringBuilder();
            for (int p : inChapter) {
                for (PageText.Word w : textNow(p).words) {
                    out.append(PageText.stripped(w.w));
                }
            }
            return out.toString();
        });
    }

    /** The page an EPUB anchor (chapter, offset in its stripped text) is on now; -1 if none. */
    public int pageOf(final int chapter, final int offset) throws Exception {
        return call(() -> {
            final int count = doc.countChapters();
            if (chapter < 0 || chapter >= count) {
                return -1;
            }
            final int first = doc.pageNumberFromLocation(new Location(chapter, 0));
            final int n = doc.countPages(chapter);
            for (int p = first; p < first + n; p++) {
                final PageText pt = textNow(p);
                if (offset < pt.chapterStart + pt.strippedLength || p == first + n - 1) {
                    return p;
                }
            }
            return first;
        });
    }

    public String chapterHref(final int chapter) {
        return EpubPackage.of(file).href(chapter);
    }

    /** The contents, every level, depth first: the order the Android outline list has. */
    public List<TocItem> outline() throws Exception {
        return call(() -> {
            final List<TocItem> out = new ArrayList<TocItem>();
            final Outline[] root = doc.loadOutline();
            flatten(root, 0, out);
            for (TocItem t : out) {
                try {
                    final Location loc = doc.resolveLink(t.outline);
                    t.page = loc == null ? 0 : doc.pageNumberFromLocation(loc) + 1;
                } catch (Exception e) {
                    t.page = 0;
                }
            }
            return out;
        });
    }

    private static void flatten(final Outline[] items, final int level, final List<TocItem> out) {
        if (items == null) {
            return;
        }
        for (Outline o : items) {
            out.add(new TocItem(o.title == null ? "" : o.title.trim(), level, o));
            flatten(o.down, level + 1, out);
        }
    }

    /** Every place the text is found, page by page, each hit as rectangles normalized to its page. */
    public List<Hit> search(final String needle, final java.util.function.BooleanSupplier cancelled) throws Exception {
        return call(() -> {
            final List<Hit> out = new ArrayList<Hit>();
            for (int i = 0; i < pages && !cancelled.getAsBoolean(); i++) {
                final Page p = doc.loadPage(i);
                try {
                    final Rect b = p.getBounds();
                    final Quad[][] hits = p.search(needle);
                    if (hits == null) {
                        continue;
                    }
                    for (Quad[] hit : hits) {
                        final List<Rectangle2D.Float> rects = new ArrayList<Rectangle2D.Float>();
                        for (Quad q : hit) {
                            final Rect r = q.toRect();
                            rects.add(new Rectangle2D.Float((r.x0 - b.x0) / (b.x1 - b.x0), (r.y0 - b.y0) / (b.y1 - b.y0),
                                    (r.x1 - r.x0) / (b.x1 - b.x0), (r.y1 - r.y0) / (b.y1 - b.y0)));
                        }
                        out.add(new Hit(i, rects));
                    }
                } finally {
                    p.destroy();
                }
            }
            return out;
        });
    }

    @Override public void close() {
        try {
            call(() -> {
                if (doc != null) {
                    doc.destroy();
                }
                return null;
            });
        } catch (Exception ignored) {
        }
        engine.shutdown();
    }
}
