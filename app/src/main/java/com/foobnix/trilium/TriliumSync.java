package com.foobnix.trilium;

import com.foobnix.trilium.TriliumClient.Kind;
import com.foobnix.trilium.TriliumClient.TriliumException;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends one queued operation to Trilium: parent → category → "title — author" → chapter → quote.
 *
 * Every step is "make sure this note is there": it is looked up by its derived ID
 * ({@link TriliumNotes}) first and made only when missing. A step that already happened - on an
 * earlier try whose answer was lost, or on another device - is found and kept as it is, so a retry
 * never makes a copy and never writes over what the reader has since changed in Trilium.
 *
 * Plain Java on purpose: the JVM tests run it against a real TriliumNext.
 */
public class TriliumSync {

    public static final String LABEL_CATEGORY = "libreraCategory";
    public static final String LABEL_BOOK = "libreraBook";
    public static final String LABEL_CHAPTER = "libreraChapter";
    public static final String LABEL_QUOTE = "libreraQuote";
    public static final String LABEL_COMMENT = "libreraComment";
    /** The quote's meaning, from its colour: a label, never a folder. */
    public static final String LABEL_MEANING = "kategoria";

    /** Nothing will change by trying again; the reader has to look at the settings. */
    public static class Blocked extends IOException {
        public final String reason;
        public final JSONArray candidates;

        public Blocked(String reason, String message, JSONArray candidates) {
            super(message);
            this.reason = reason;
            this.candidates = candidates;
        }
    }

    public static final String BLOCKED_PARENT = "parent";
    public static final String BLOCKED_AMBIGUOUS = "ambiguous";
    public static final String BLOCKED_FOREIGN = "foreign";

    private final TriliumClient client;

    public TriliumSync(final TriliumClient client) {
        this.client = client;
    }

    /** @return what was found or made: categoryNoteId, bookNoteId, chapterNoteId, quoteNoteId */
    public JSONObject process(final JSONObject op) throws IOException {
        final String parentId = op.optString("parentId");
        final JSONObject book = op.optJSONObject("book");
        final JSONObject result = new JSONObject();
        if (client.getNote(parentId) == null) {
            throw new Blocked(BLOCKED_PARENT, "Notatka matka " + parentId + " nie istnieje w Trilium", null);
        }
        final String type = op.optString("type", "quote");
        if ("move".equals(type)) {
            move(op, result);
            return result;
        }

        final String bookNoteId = ensureBook(parentId, book, result);
        String under = bookNoteId;
        final JSONObject chapter = op.optJSONObject("chapter");
        if (chapter != null && chapter.optString("key").length() > 0) {
            under = ensure(TriliumNotes.chapterId(parentId, book.optString("key"), chapter.optString("key")),
                    bookNoteId, chapter.optString("title"), "", LABEL_CHAPTER, chapter.optString("key"), null).id;
            put(result, "chapterNoteId", under);
        }

        final JSONObject q = op.optJSONObject("quote") != null ? op.optJSONObject("quote") : new JSONObject();
        final String comment = q.optString("comment").trim();
        final Map<String, String> labels = new LinkedHashMap<String, String>();
        if (q.optString("label").trim().length() > 0) {
            labels.put(LABEL_MEANING, q.optString("label").trim());
        }
        final String html = TriliumNotes.quoteHtml(q.optString("text"), comment, q.optString("source"),
                chapter == null ? "" : chapter.optString("title"), q.optString("location"), q.optString("date"));
        final Ensured quote = ensure(TriliumNotes.quoteId(parentId, book.optString("key"), q.optString("locKey")),
                under, TriliumNotes.title(comment, q.optString("text")), html, LABEL_QUOTE, q.optString("locKey"),
                labels);
        put(result, "quoteNoteId", quote.id);

        // The quote was there before this operation (another device, or saved before with another
        // thought): the new thought goes beside it as a note of its own, the old text stays as it is
        if (comment.length() > 0 && !quote.created && !containsComment(quote.id, comment)) {
            final Ensured c = ensure(TriliumNotes.commentId(quote.id, comment), quote.id,
                    "Komentarz: " + TriliumNotes.title(comment, ""), TriliumNotes.commentHtml(comment, q.optString("commentDate", q.optString("date"))),
                    LABEL_COMMENT, TriliumNotes.sha256(comment).substring(0, 16), null);
            put(result, "commentNoteId", c.id);
        }
        return result;
    }

    private boolean containsComment(final String quoteId, final String comment) throws IOException {
        final String content = client.getContent(quoteId);
        final String escaped = TriliumNotes.escape(comment);
        if (content.contains(escaped)) {
            return true;
        }
        // a comment added earlier as a note of its own
        final JSONObject note = client.getNote(TriliumNotes.commentId(quoteId, comment));
        return note != null;
    }

    private String ensureBook(final String parentId, final JSONObject book, final JSONObject result) throws IOException {
        final String key = book.optString("key");
        final String id = TriliumNotes.bookId(parentId, key);
        // Found by its ID wherever it is now - moved or renamed in Trilium it is still this book
        for (int n = 0; n < 5; n++) {
            final JSONObject note = client.getNote(TriliumNotes.retryId(id, n));
            if (note != null && isOurs(note, null, LABEL_BOOK, key)) {
                put(result, "bookNoteId", note.optString("noteId"));
                return note.optString("noteId");
            }
            if (note == null) {
                break;
            }
        }
        final String container = ensureCategory(parentId, book, result);
        final String bookId = ensure(id, container,
                TriliumNotes.bookTitle(book.optString("title"), book.optString("author")), "", LABEL_BOOK, key,
                null).id;
        put(result, "bookNoteId", bookId);
        return bookId;
    }

    /** Where a new book goes: its category under the parent, or the parent itself. */
    String ensureCategory(final String parentId, final JSONObject book, final JSONObject result) throws IOException {
        final String category = book.optString("category").trim();
        if (category.isEmpty()) {
            return parentId;
        }
        final String chosen = book.optString("categoryNoteId");
        if (chosen.length() > 0 && client.getNote(chosen) != null) {
            put(result, "categoryNoteId", chosen);
            return chosen;
        }
        final String id = TriliumNotes.categoryId(parentId, category);
        final JSONObject own = client.getNote(id);
        if (own != null && isOurs(own, parentId, LABEL_CATEGORY, category)) {
            put(result, "categoryNoteId", id);
            return id;
        }
        // One the reader made in Trilium by hand is used when it is the only one of that name
        final List<JSONObject> same = childrenTitled(parentId, category);
        if (same.size() == 1) {
            final String found = same.get(0).optString("noteId");
            put(result, "categoryNoteId", found);
            return found;
        }
        if (same.size() > 1) {
            final JSONArray candidates = new JSONArray();
            for (JSONObject n : same) {
                candidates.put(n);
            }
            throw new Blocked(BLOCKED_AMBIGUOUS, "Kilka notatek „" + category + "” pod matką - wybierz właściwą",
                    candidates);
        }
        final String made = ensure(id, parentId, category, "", LABEL_CATEGORY, category, null).id;
        put(result, "categoryNoteId", made);
        return made;
    }

    List<JSONObject> childrenTitled(final String parentId, final String title) throws IOException {
        final String q = "note.title = \"" + title.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        final JSONArray found = client.search(q, parentId, true, 50);
        final List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; i < found.length(); i++) {
            final JSONObject n = found.optJSONObject(i);
            // the search matches loosely; the title has to be the very same
            if (n != null && title.equals(n.optString("title").trim()) && contains(n.optJSONArray("parentNoteIds"), parentId)) {
                out.add(n);
            }
        }
        return out;
    }

    /** Moves the book to another category, keeping it, its chapters and quotes, and its other places. */
    private void move(final JSONObject op, final JSONObject result) throws IOException {
        final String parentId = op.optString("parentId");
        final JSONObject book = op.optJSONObject("book");
        final JSONObject move = op.optJSONObject("move");
        final String bookId = TriliumNotes.bookId(parentId, book.optString("key"));
        final JSONObject note = client.getNote(bookId);
        if (note == null) {
            return; // never sent: the next quote makes it where it now belongs
        }
        final JSONObject to = new JSONObject();
        put(to, "key", book.optString("key"));
        put(to, "category", move.optString("to"));
        put(to, "categoryNoteId", move.optString("toNoteId"));
        final String target = ensureCategory(parentId, to, result);
        String from = move.optString("fromNoteId", "");
        if (from.isEmpty()) {
            from = move.optString("from").trim().isEmpty() ? parentId
                    : TriliumNotes.categoryId(parentId, move.optString("from"));
        }
        client.createBranch(bookId, target);
        // Only the one branch it is moved out of goes; clones elsewhere stay where they are
        final JSONObject now = client.getNote(bookId);
        final JSONArray branches = now.optJSONArray("parentBranchIds");
        if (from.length() > 0 && !from.equals(target) && branches != null) {
            for (int i = 0; i < branches.length(); i++) {
                final JSONObject branch = client.getBranch(branches.optString(i));
                if (from.equals(branch.optString("parentNoteId"))) {
                    client.deleteBranch(branch.optString("branchId"));
                }
            }
        }
        put(result, "bookNoteId", bookId);
    }

    static class Ensured {
        final String id;
        final boolean created;

        Ensured(String id, boolean created) {
            this.id = id;
            this.created = created;
        }
    }

    /**
     * The note with this ID under this parent, made when missing.
     *
     * Labels are written before the identifying one, so a note carrying that label is complete; one
     * without it was made by an attempt that stopped half way, and only then are the labels added.
     */
    Ensured ensure(final String baseId, final String parentId, final String title, final String html,
                   final String idLabel, final String idValue, final Map<String, String> labels) throws IOException {
        for (int n = 0; n < 5; n++) {
            final String id = TriliumNotes.retryId(baseId, n);
            JSONObject note = client.getNote(id);
            boolean created = false;
            if (note == null) {
                try {
                    client.createNote(id, parentId, title, html);
                    created = true;
                } catch (TriliumException e) {
                    if (e.kind != Kind.CONFLICT) {
                        throw e;
                    }
                }
                note = client.getNote(id);
                if (note == null) {
                    continue; // the ID belongs to a note deleted in Trilium
                }
            }
            if (!isOurs(note, parentId, idLabel, idValue)) {
                throw new Blocked(BLOCKED_FOREIGN, "Notatka " + id + " w Trilium nie jest notatką Librery", null);
            }
            if (!hasLabel(note, idLabel)) {
                if (labels != null) {
                    for (Map.Entry<String, String> l : labels.entrySet()) {
                        if (!hasLabel(note, l.getKey())) {
                            label(id, l.getKey(), l.getValue());
                        }
                    }
                }
                label(id, idLabel, idValue);
            }
            return new Ensured(id, created);
        }
        throw new Blocked(BLOCKED_FOREIGN, "Nie można utworzyć notatki " + baseId, null);
    }

    private void label(final String noteId, final String name, final String value) throws IOException {
        try {
            client.createLabel(TriliumNotes.attributeId(noteId, name), noteId, name, value);
        } catch (TriliumException e) {
            if (e.kind != Kind.CONFLICT) {
                throw e;
            }
        }
    }

    /**
     * Whether a note found under a derived ID is the one Librera meant: it carries the identifying
     * label with this value, or - not yet labelled - it sits where Librera would have put it.
     */
    static boolean isOurs(final JSONObject note, final String parentId, final String name, final String value) {
        final JSONArray attrs = note.optJSONArray("attributes");
        if (attrs != null) {
            for (int i = 0; i < attrs.length(); i++) {
                final JSONObject a = attrs.optJSONObject(i);
                if (a != null && "label".equals(a.optString("type")) && name.equals(a.optString("name"))) {
                    return value.equals(a.optString("value"));
                }
            }
        }
        return parentId != null && contains(note.optJSONArray("parentNoteIds"), parentId);
    }

    static boolean hasLabel(final JSONObject note, final String name) {
        final JSONArray attrs = note.optJSONArray("attributes");
        if (attrs != null) {
            for (int i = 0; i < attrs.length(); i++) {
                final JSONObject a = attrs.optJSONObject(i);
                if (a != null && "label".equals(a.optString("type")) && name.equals(a.optString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean contains(final JSONArray a, final String v) {
        if (a == null || v == null) {
            return false;
        }
        for (int i = 0; i < a.length(); i++) {
            if (v.equals(a.optString(i))) {
                return true;
            }
        }
        return false;
    }

    static void put(final JSONObject o, final String k, final Object v) {
        try {
            o.put(k, v);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }
}
