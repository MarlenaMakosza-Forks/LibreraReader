package com.foobnix.trilium;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * What Save writes for a quote, worked out as {@link TriliumQuoteDialog} works it out on the phone:
 * the same book key, location key, chapter, operation and local records, so the queue, the sync
 * and its de-duplication (all shared code) see the very same entries from either app.
 */
public final class DeskQuote {

    private DeskQuote() {
    }

    /** What was selected (TriliumQuoteDialog.Selection), filled in by the reader. */
    public static class Selection {
        public String text = "";
        public String color = "";
        /** 0-based page of the current layout. */
        public int page = -1;
        /** PDF: the selected lines, PageText.write form. */
        public String rects = "";
        /** EPUB: the CFI of the selection, "" when none could be named. */
        public String cfi = "";
        /** EPUB without a CFI: the page's text, for the text location. */
        public String pt = "";
        public float percent;
        public String path;
        public boolean textFormat;
        public String metaTitle = "";
        public String metaAuthor = "";
        public long time = System.currentTimeMillis();
        public int occurrence;
    }

    /** One entry of the contents: its 1-based page now, and its title. */
    public static class Toc {
        public final int page;
        public final String title;

        public Toc(int page, String title) {
            this.page = page;
            this.title = title;
        }
    }

    public static class Quote {
        public Selection s;
        public String bookKey;
        public String locKey;
        public String location;
        public String chapterKey = "";
        public String chapterTitle = "";
        public String opId = UUID.randomUUID().toString();
    }

    public static Quote prepare(final Selection s, final List<Toc> outline) throws Exception {
        final Quote q = new Quote();
        q.s = s;
        q.bookKey = bookKey(new File(s.path));
        final int page1 = s.page + 1;
        final String pct = String.format(Locale.ROOT, "%.0f%%", s.percent * 100);
        if (!s.textFormat) {
            q.locKey = "page:" + page1 + ":" + s.rects;
            q.location = "PDF, strona " + page1;
        } else if (s.cfi.length() > 0) {
            q.locKey = "cfi:" + s.cfi;
            q.location = "EPUB CFI " + s.cfi + " (ok. " + pct + ")";
        } else {
            // shortcut: as on the phone with MuPDF, a page of this layout and the occurrence on it;
            // a font or window change makes the same quote a new place. Only when no CFI is found.
            q.locKey = "text:" + TriliumNotes.sha256(s.pt).substring(0, 16) + ":" + s.occurrence + ":"
                    + TriliumNotes.sha256(s.text).substring(0, 16);
            q.location = "ok. " + pct + " (strona " + page1 + " w bieżącym układzie)";
        }
        chapter(outline, page1, q);
        return q;
    }

    /** The last entry of the contents starting at or before the selection's page; none before the first. */
    static void chapter(final List<Toc> outline, final int page1, final Quote q) {
        if (outline == null) {
            return;
        }
        int best = -1;
        for (int i = 0; i < outline.size(); i++) {
            final Toc o = outline.get(i);
            if (o.page > 0 && o.page <= page1 && (best < 0 || o.page >= outline.get(best).page)) {
                best = i;
            }
        }
        if (best >= 0) {
            final String title = outline.get(best).title == null ? "" : outline.get(best).title.trim();
            if (!title.isEmpty()) {
                q.chapterKey = "toc:" + best + ":" + title;
                q.chapterTitle = TriliumNotes.chapterTitle(best, title);
            }
        }
    }

    /** The book's key, kept per file so a big book is not read again on every quote. */
    public static String bookKey(final File file) throws Exception {
        final TriliumStore store = DeskConfig.store();
        final String cacheKey = file.getPath() + "|" + file.length() + "|" + file.lastModified();
        final JSONObject cached = store.get("files", TriliumNotes.sha256(cacheKey));
        if (cached != null && cached.optString("key").length() > 0) {
            return cached.optString("key");
        }
        final String key = TriliumBookId.of(file);
        final JSONObject rec = new JSONObject();
        rec.put("key", key);
        store.merge("files", TriliumNotes.sha256(cacheKey), rec);
        return key;
    }

    public static JSONObject book(final String bookKey) {
        return DeskConfig.store().get(TriliumRunner.TABLE_BOOKS, bookKey);
    }

    public static String quoteKey(final DeskConfig config, final Quote q) {
        return TriliumNotes.quoteId(config.parentId, q.bookKey, q.locKey);
    }

    /** The book's record after the book dialog's Save. */
    public static void saveBook(final Quote q, final String title, final String author, final String category,
                                final String oldCategory) throws Exception {
        final JSONObject rec = new JSONObject();
        rec.put("title", title);
        rec.put("author", author);
        rec.put("category", category);
        rec.put("decided", true);
        if (!category.equals(oldCategory)) {
            rec.put("categoryNoteId", "");
        }
        DeskConfig.store().merge(TriliumRunner.TABLE_BOOKS, q.bookKey, rec);
    }

    /** The book moved to another category, as an operation of the queue. */
    public static void enqueueMove(final DeskConfig config, final Quote q, final JSONObject old, final String to)
            throws Exception {
        final JSONObject op = baseOp(config, q.bookKey, old);
        op.put("type", "move");
        final JSONObject move = new JSONObject();
        move.put("from", old.optString("category"));
        move.put("fromNoteId", old.optString("categoryNoteId"));
        move.put("to", to);
        op.put("move", move);
        DeskConfig.store().enqueue(op);
    }

    public static int quotesOf(final String bookKey) {
        int quotes = 0;
        final JSONObject all = DeskConfig.store().all(TriliumRunner.TABLE_QUOTES);
        final java.util.Iterator<String> it = all.keys();
        while (it.hasNext()) {
            if (bookKey.equals(all.optJSONObject(it.next()).optString("bookKey"))) {
                quotes++;
            }
        }
        return quotes;
    }

    public static String targetPath(final DeskConfig config, final Quote q) {
        final JSONObject b = book(q.bookKey);
        final StringBuilder p = new StringBuilder(config.parentTitle.isEmpty() ? config.parentId : config.parentTitle);
        if (b != null && b.optString("category").length() > 0) {
            p.append(" / ").append(b.optString("category"));
        }
        p.append(" / ").append(b == null ? "" : TriliumNotes.bookTitle(b.optString("title"), b.optString("author")));
        if (q.chapterTitle.length() > 0) {
            p.append(" / ").append(q.chapterTitle);
        }
        return p.toString();
    }

    static JSONObject baseOp(final DeskConfig config, final String bookKey, final JSONObject b) throws Exception {
        final JSONObject op = new JSONObject();
        op.put("opId", UUID.randomUUID().toString());
        op.put("server", config.normalizedServer());
        op.put("parentId", config.parentId);
        final JSONObject book = new JSONObject();
        book.put("key", bookKey);
        book.put("title", b.optString("title"));
        book.put("author", b.optString("author"));
        book.put("category", b.optString("category"));
        book.put("categoryNoteId", b.optString("categoryNoteId"));
        op.put("book", book);
        return op;
    }

    /** Save: the whole entry, with where it goes, written to the queue on the disk. */
    public static void enqueueQuote(final DeskConfig config, final Quote q, final String quoteKey, final String comment,
                                    final String label) throws Exception {
        final JSONObject b = book(q.bookKey);
        final JSONObject op = baseOp(config, q.bookKey, b == null ? new JSONObject() : b);
        op.put("opId", q.opId);
        op.put("type", "quote");
        op.put("quoteKey", quoteKey);
        if (q.chapterKey.length() > 0) {
            final JSONObject ch = new JSONObject();
            ch.put("key", q.chapterKey);
            ch.put("title", q.chapterTitle);
            op.put("chapter", ch);
        }
        final String date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(q.s.time));
        final JSONObject quote = new JSONObject();
        quote.put("locKey", q.locKey);
        quote.put("text", q.s.text);
        quote.put("comment", comment == null ? "" : comment.trim());
        quote.put("label", label);
        quote.put("color", q.s.color);
        quote.put("location", q.location);
        quote.put("date", date);
        quote.put("commentDate", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date()));
        quote.put("source", TriliumNotes.bookTitle(op.getJSONObject("book").optString("title"),
                op.getJSONObject("book").optString("author")));
        op.put("quote", quote);
        final TriliumStore store = DeskConfig.store();
        store.enqueue(op);
        final JSONObject known = store.get(TriliumRunner.TABLE_QUOTES, quoteKey);
        final JSONObject rec = new JSONObject();
        rec.put("bookKey", q.bookKey);
        rec.put("title", TriliumNotes.title(comment, q.s.text));
        if (known == null || !TriliumRunner.STATUS_SAVED.equals(known.optString("status"))) {
            rec.put("status", TriliumRunner.STATUS_QUEUED);
        }
        store.merge(TriliumRunner.TABLE_QUOTES, quoteKey, rec);
    }
}
