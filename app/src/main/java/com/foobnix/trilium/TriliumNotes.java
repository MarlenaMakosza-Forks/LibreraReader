package com.foobnix.trilium;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * What a quote becomes in Trilium: the note IDs, titles and HTML body.
 *
 * Every ID is derived from what the note stands for (the parent note, the book, the place in it),
 * never from the time or a random number. A retry, a second device or a lost HTTP response asks
 * Trilium for the very same note again, which it answers with that note or a 409 - never a copy.
 */
public final class TriliumNotes {

    private TriliumNotes() {
    }

    public static String sha256(final String text) {
        try {
            final byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            final StringBuilder out = new StringBuilder();
            for (byte b : d) {
                out.append(String.format("%02x", b & 0xff));
            }
            return out.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** An ETAPI entity ID (letters, digits; 4..128): "lb" and 120 bits of the hash of the parts. */
    public static String id(final String... parts) {
        final StringBuilder key = new StringBuilder();
        for (String p : parts) {
            key.append(p == null ? "" : p).append('\u0000');
        }
        return "lb" + sha256(key.toString()).substring(0, 30);
    }

    public static String categoryId(String parentId, String category) {
        return id("category", parentId, category.trim().toLowerCase(java.util.Locale.ROOT));
    }

    public static String bookId(String parentId, String bookKey) {
        return id("book", parentId, bookKey);
    }

    public static String chapterId(String parentId, String bookKey, String chapterKey) {
        return id("chapter", parentId, bookKey, chapterKey);
    }

    public static String quoteId(String parentId, String bookKey, String locationKey) {
        return id("quote", parentId, bookKey, locationKey);
    }

    public static String commentId(String quoteId, String comment) {
        return id("comment", quoteId, comment.trim());
    }

    public static String attributeId(String noteId, String name) {
        return id("attr", noteId, name);
    }

    /** The n-th fallback of an ID whose note was deleted in Trilium (which keeps the ID taken). */
    public static String retryId(String id, int n) {
        return n == 0 ? id : id("again", id, "" + n);
    }

    public static String escape(final String text) {
        if (text == null) {
            return "";
        }
        final StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '&': out.append("&amp;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                case '\n': out.append("<br>"); break;
                case '\r': break;
                default:
                    // control characters have no place in a note
                    if (c >= 0x20 || c == '\t') {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }

    /** A short title: the start of the comment, or of the quote, cut at a word. */
    public static String title(final String comment, final String quote) {
        String t = comment != null && comment.trim().length() > 0 ? comment : quote;
        t = t == null ? "" : t.replaceAll("\\s+", " ").trim();
        final int max = 60;
        if (t.length() <= max) {
            return t.isEmpty() ? "Cytat" : t;
        }
        int cut = t.lastIndexOf(' ', max);
        if (cut < max / 2) {
            cut = max;
        }
        return t.substring(0, cut).replaceAll("[\\s,.;:–—-]+$", "") + "…";
    }

    public static String bookTitle(final String title, final String author) {
        final String t = title == null ? "" : title.trim();
        final String a = author == null ? "" : author.trim();
        return a.isEmpty() ? t : t + " — " + a;
    }

    /** "02. The Nature of Complexity": the place in the contents tells two equal titles apart. */
    public static String chapterTitle(final int index, final String title) {
        return String.format(java.util.Locale.ROOT, "%02d. %s", index + 1, title == null ? "" : title.trim());
    }

    /** The quote's body: the quote, the reader's own thought apart from it, and where it is from. */
    public static String quoteHtml(final String quote, final String comment, final String source,
                                   final String chapter, final String location, final String date) {
        final StringBuilder h = new StringBuilder();
        h.append("<blockquote><p>").append(escape(quote == null ? "" : quote.trim())).append("</p></blockquote>");
        if (comment != null && comment.trim().length() > 0) {
            h.append("<p><strong>Komentarz:</strong></p><p>").append(escape(comment.trim())).append("</p>");
        }
        h.append("<p><small>");
        h.append("Źródło: ").append(escape(source));
        if (chapter != null && chapter.length() > 0) {
            h.append("<br>Rozdział: ").append(escape(chapter));
        }
        h.append("<br>Lokalizacja: ").append(escape(location));
        h.append("<br>Zaznaczono: ").append(escape(date));
        h.append("</small></p>");
        return h.toString();
    }

    public static String commentHtml(final String comment, final String date) {
        return "<p>" + escape(comment.trim()) + "</p><p><small>Dodano: " + escape(date) + "</small></p>";
    }
}
