package com.foobnix.trilium;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.RectF;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.LOG;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppAnnotation;
import com.foobnix.pdf.info.AnnotationsFinder;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.model.OutlineLinkWrapper;
import com.foobnix.pdf.info.wrapper.DocumentController;

import org.ebookdroid.core.codec.CodecDocument;
import org.ebookdroid.droids.mupdf.codec.TextWord;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * "Add to Trilium": a small dialog over the book - the quote, an optional thought, the quote's
 * category and where it goes - and Save, which only writes the quote to the queue on the device.
 * The book stays where it was; the network is the worker's business.
 */
public final class TriliumQuoteDialog {

    private TriliumQuoteDialog() {
    }

    /** What was selected, read on the UI thread before the selection is cleared. */
    public static class Selection {
        String text = "";
        String color = "";
        int page = -1;
        List<RectF> rects;
        String cfi = "";
        String pt = "";
        float percent;
        String path;
        boolean textFormat;
        String metaTitle = "";
        String metaAuthor = "";
        long time = System.currentTimeMillis();
        int occurrence;
    }

    /** @param mark a mark in the book being sent, with its colour; null for a fresh selection */
    public static Selection capture(final DocumentController dc, final AppAnnotation mark, final String shownText) {
        final Selection s = new Selection();
        try {
            s.path = dc.getCurrentBook().getPath();
            s.textFormat = dc.isTextFormat();
            s.percent = dc.getPercentage();
            final FileMeta meta = dc.getBookFileMeta();
            if (meta != null) {
                s.metaTitle = nn(meta.getTitle());
                s.metaAuthor = nn(meta.getAuthor());
            }
            if (mark != null) {
                s.text = nn(mark.text);
                s.color = nn(mark.color);
                s.page = mark.page;
                s.cfi = nn(mark.cfi);
                s.pt = nn(mark.pt);
                s.rects = AnnotationsFinder.parse(mark.rects);
                return s;
            }
            s.text = shownText == null ? "" : shownText.trim();
            final int[] page = {-1};
            final List<TextWord> words = dc.getSelectedWords(page);
            if (words != null && !words.isEmpty()) {
                s.page = page[0];
                s.rects = AnnotationsFinder.mergeLines(words);
                final int[] place = dc.getSelectionPlace(s.text);
                s.occurrence = place == null ? 0 : place[1];
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return s;
    }

    /** Reads what needs the engine or the file off the UI thread, then shows the dialog. */
    public static void show(final Activity a, final DocumentController dc, final Selection s) {
        if (s == null || TextUtils.isEmpty(s.text) || s.page < 0) {
            Toast.makeText(a, R.string.trilium_no_selection, Toast.LENGTH_SHORT).show();
            return;
        }
        final TriliumConfig config = TriliumConfig.load(a);
        if (!config.isReady(a)) {
            Toast.makeText(a, R.string.trilium_not_configured, Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(a, TriliumSettingsActivity.class));
            return;
        }
        final Toast preparing = Toast.makeText(a, R.string.trilium_preparing, Toast.LENGTH_SHORT);
        new Thread("@T Trilium prepare") {
            @Override public void run() {
                try {
                    final Quote q = prepare(a, dc, s);
                    a.runOnUiThread(() -> {
                        preparing.cancel();
                        if (!a.isFinishing()) {
                            withBook(a, q, () -> quoteDialog(a, q));
                        }
                    });
                } catch (Exception e) {
                    LOG.e(e);
                    a.runOnUiThread(() -> Toast.makeText(a, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show());
                }
            }
        }.start();
    }

    /** Everything Save writes, worked out from the selection. */
    static class Quote {
        Selection s;
        String bookKey;
        String locKey;
        String location;
        String chapterKey = "";
        String chapterTitle = "";
        String opId = UUID.randomUUID().toString();
    }

    static Quote prepare(final Context c, final DocumentController dc, final Selection s) throws Exception {
        final Quote q = new Quote();
        q.s = s;
        q.bookKey = bookKey(c, new File(s.path));
        final int page1 = s.page + 1;
        final String pct = String.format(Locale.ROOT, "%.0f%%", s.percent * 100);
        if (!s.textFormat) {
            // A fixed page: the page and the words' rectangles on it are the same on every device
            q.locKey = "page:" + page1 + ":" + AnnotationsFinder.write(s.rects == null ? new ArrayList<RectF>() : s.rects);
            q.location = "PDF, strona " + page1;
        } else {
            final CodecDocument doc = dc.getCodecDocument();
            if (s.cfi.isEmpty() && doc != null && s.rects != null && !s.rects.isEmpty()) {
                s.cfi = nn(doc.getLocation(page1, s.rects));
            }
            if (s.cfi.length() > 0) {
                q.locKey = "cfi:" + s.cfi;
                q.location = "EPUB CFI " + s.cfi + " (ok. " + pct + ")";
            } else {
                // shortcut: MuPDF names no finer place than a laid-out page; the page's own text and
                // the occurrence on it hold for this layout, a font change makes the same quote a new place
                if (s.pt.isEmpty() && doc != null) {
                    s.pt = nn(doc.getBookmarkText(page1));
                }
                q.locKey = "text:" + TriliumNotes.sha256(s.pt).substring(0, 16) + ":" + s.occurrence + ":"
                        + TriliumNotes.sha256(s.text).substring(0, 16);
                q.location = "ok. " + pct + " (strona " + page1 + " w bieżącym układzie)";
            }
        }
        chapter(dc, page1, q);
        return q;
    }

    /** The last entry of the contents starting at or before the selection's page; none before the first. */
    static void chapter(final DocumentController dc, final int page1, final Quote q) {
        final List<OutlineLinkWrapper> outline = dc.getCurrentOutline();
        if (outline == null) {
            return;
        }
        int best = -1;
        for (int i = 0; i < outline.size(); i++) {
            final OutlineLinkWrapper o = outline.get(i);
            if (o.targetPage > 0 && o.targetPage <= page1
                    && (best < 0 || o.targetPage >= outline.get(best).targetPage)) {
                best = i;
            }
        }
        if (best >= 0) {
            final String title = nn(outline.get(best).getTitleAsString()).trim();
            if (!title.isEmpty()) {
                q.chapterKey = "toc:" + best + ":" + title;
                q.chapterTitle = TriliumNotes.chapterTitle(best, title);
            }
        }
    }

    /** The book's key, kept per file so a big book is not read again on every quote. */
    static String bookKey(final Context c, final File file) throws Exception {
        final TriliumStore store = TriliumConfig.store(c);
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

    // ---- the book: asked once ----

    static JSONObject book(final Context c, final String bookKey) {
        return TriliumConfig.store(c).get(TriliumRunner.TABLE_BOOKS, bookKey);
    }

    private static void withBook(final Activity a, final Quote q, final Runnable then) {
        final JSONObject b = book(a, q.bookKey);
        if (b != null && b.optBoolean("decided")) {
            then.run();
        } else {
            bookDialog(a, q, then);
        }
    }

    static void bookDialog(final Activity a, final Quote q, final Runnable then) {
        final TriliumConfig config = TriliumConfig.load(a);
        final JSONObject old = book(a, q.bookKey);
        final LinearLayout box = column(a);
        final EditText title = edit(a, a.getString(R.string.trilium_book_title));
        final EditText author = edit(a, a.getString(R.string.trilium_book_author));
        final String fileName = ExtUtils.getFileNameWithoutExt(new File(q.s.path).getName());
        title.setText(old != null ? old.optString("title") : q.s.metaTitle.isEmpty() ? fileName : q.s.metaTitle);
        author.setText(old != null ? old.optString("author") : q.s.metaAuthor);
        box.addView(label(a, a.getString(R.string.trilium_book_title)));
        box.addView(title);
        box.addView(label(a, a.getString(R.string.trilium_book_author)));
        box.addView(author);
        box.addView(label(a, a.getString(R.string.trilium_book_category)));
        final Spinner category = new Spinner(a);
        final List<String> items = new ArrayList<String>();
        items.add(a.getString(R.string.trilium_no_category));
        items.addAll(config.categories);
        items.add(a.getString(R.string.trilium_new_category));
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(a, android.R.layout.simple_spinner_dropdown_item, items);
        category.setAdapter(adapter);
        final String oldCategory = old == null ? "" : old.optString("category");
        final int at = config.categories.indexOf(oldCategory);
        category.setSelection(at >= 0 ? at + 1 : 0);
        category.setContentDescription(a.getString(R.string.trilium_book_category));
        box.addView(category);
        final TextView hint = label(a, a.getString(R.string.trilium_book_hint));
        hint.setAlpha(0.7f);
        box.addView(hint);

        category.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos == items.size() - 1) {
                    final EditText name = edit(a, a.getString(R.string.trilium_new_category));
                    new AlertDialog.Builder(a).setTitle(R.string.trilium_new_category).setView(pad(a, name))
                            .setPositiveButton(android.R.string.ok, (d, w) -> {
                                final String n = name.getText().toString().trim();
                                if (n.isEmpty()) {
                                    category.setSelection(0);
                                    return;
                                }
                                if (!config.categories.contains(n)) {
                                    config.categories.add(n);
                                    config.save(a);
                                    items.add(items.size() - 1, n);
                                    adapter.notifyDataSetChanged();
                                }
                                category.setSelection(items.indexOf(n));
                            })
                            .setNegativeButton(android.R.string.cancel, (d, w) -> category.setSelection(0))
                            .show();
                }
            }

            @Override public void onNothingSelected(android.widget.AdapterView<?> p) {
            }
        });

        new AlertDialog.Builder(a)
                .setTitle(R.string.trilium_book)
                .setView(scroll(a, box))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.trilium_save, (d, w) -> {
                    final int pos = category.getSelectedItemPosition();
                    final String chosen = pos <= 0 || pos >= items.size() - 1 ? "" : items.get(pos);
                    final String bookTitle = title.getText().toString().trim().isEmpty() ? fileName
                            : title.getText().toString().trim();
                    final Runnable save = () -> {
                        try {
                            final JSONObject rec = new JSONObject();
                            rec.put("title", bookTitle);
                            rec.put("author", author.getText().toString().trim());
                            rec.put("category", chosen);
                            rec.put("decided", true);
                            if (!chosen.equals(oldCategory)) {
                                rec.put("categoryNoteId", "");
                            }
                            TriliumConfig.store(a).merge(TriliumRunner.TABLE_BOOKS, q.bookKey, rec);
                        } catch (Exception e) {
                            LOG.e(e);
                        }
                        then.run();
                    };
                    // The book is in Trilium already: say what moves before anything does
                    if (old != null && old.optString("bookNoteId").length() > 0 && !chosen.equals(oldCategory)) {
                        confirmMove(a, q, old, chosen, save);
                    } else {
                        save.run();
                    }
                })
                .show();
    }

    private static void confirmMove(final Activity a, final Quote q, final JSONObject old, final String to,
                                    final Runnable save) {
        final TriliumConfig config = TriliumConfig.load(a);
        final String parent = config.parentTitle.isEmpty() ? config.parentId : config.parentTitle;
        final String from = old.optString("category").isEmpty() ? parent : old.optString("category");
        final String target = to.isEmpty() ? parent : to;
        int quotes = 0;
        final JSONObject all = TriliumConfig.store(a).all(TriliumRunner.TABLE_QUOTES);
        final java.util.Iterator<String> it = all.keys();
        while (it.hasNext()) {
            if (q.bookKey.equals(all.optJSONObject(it.next()).optString("bookKey"))) {
                quotes++;
            }
        }
        new AlertDialog.Builder(a)
                .setTitle(R.string.trilium_move_title)
                .setMessage(a.getString(R.string.trilium_move_msg,
                        TriliumNotes.bookTitle(old.optString("title"), old.optString("author")), from, target, quotes))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.trilium_move, (d, w) -> {
                    try {
                        final JSONObject op = baseOp(a, config, q.bookKey, old);
                        op.put("type", "move");
                        final JSONObject move = new JSONObject();
                        move.put("from", old.optString("category"));
                        move.put("fromNoteId", old.optString("categoryNoteId"));
                        move.put("to", to);
                        op.put("move", move);
                        TriliumConfig.store(a).enqueue(op);
                        TriliumWorker.start(a);
                    } catch (Exception e) {
                        LOG.e(e);
                    }
                    save.run();
                })
                .show();
    }

    // ---- the quote ----

    static void quoteDialog(final Activity a, final Quote q) {
        final TriliumConfig config = TriliumConfig.load(a);
        final TriliumStore store = TriliumConfig.store(a);
        final String quoteKey = TriliumNotes.quoteId(config.parentId, q.bookKey, q.locKey);
        final JSONObject known = store.get(TriliumRunner.TABLE_QUOTES, quoteKey);

        final LinearLayout box = column(a);
        final TextView snippet = new TextView(a);
        snippet.setText("„" + q.s.text + "”");
        snippet.setMaxLines(5);
        snippet.setEllipsize(TextUtils.TruncateAt.END);
        snippet.setTextIsSelectable(false);
        box.addView(snippet);

        if (known != null) {
            final TextView exists = label(a, a.getString(TriliumRunner.STATUS_SAVED.equals(known.optString("status"))
                    ? R.string.trilium_exists_saved : R.string.trilium_exists_queued));
            exists.setTextColor(0xFFE65100);
            box.addView(exists);
        }

        final EditText comment = edit(a, a.getString(R.string.trilium_comment_hint));
        comment.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        comment.setMinLines(2);
        comment.setMaxLines(6);
        comment.setSingleLine(false);
        box.addView(comment);

        box.addView(label(a, a.getString(R.string.trilium_meaning)));
        final Spinner meaning = new Spinner(a);
        final List<String> meanings = new ArrayList<String>();
        meanings.add(a.getString(R.string.trilium_no_label));
        for (String m : config.meanings.values()) {
            if (m.trim().length() > 0 && !meanings.contains(m.trim())) {
                meanings.add(m.trim());
            }
        }
        meaning.setAdapter(new ArrayAdapter<String>(a, android.R.layout.simple_spinner_dropdown_item, meanings));
        final String fromColor = config.meaningOf(q.s.color);
        meaning.setSelection(Math.max(0, meanings.indexOf(fromColor)));
        meaning.setContentDescription(a.getString(R.string.trilium_meaning));
        box.addView(meaning);

        final LinearLayout where = new LinearLayout(a);
        where.setOrientation(LinearLayout.HORIZONTAL);
        final TextView path = label(a, "");
        path.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        path.setAlpha(0.8f);
        final Button change = new Button(a, null, android.R.attr.borderlessButtonStyle);
        change.setText(R.string.trilium_change);
        where.addView(path);
        where.addView(change);
        box.addView(where);

        final TextView status = label(a, "");
        status.setAlpha(0.7f);
        box.addView(status);

        final Runnable refresh = () -> {
            path.setText(a.getString(R.string.trilium_target) + ": " + targetPath(a, q));
            final String st = TriliumWorker.status(a);
            status.setText(st);
            status.setVisibility(st.isEmpty() ? View.GONE : View.VISIBLE);
        };
        refresh.run();

        final AlertDialog dialog = new AlertDialog.Builder(a)
                .setTitle(R.string.trilium_add)
                .setView(scroll(a, box))
                .setPositiveButton(R.string.trilium_save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.trilium_settings, null)
                .create();
        dialog.setOnShowListener(d -> {
            final Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            save.setOnClickListener(v -> {
                // one tap, one entry: the button is gone before the second tap lands
                save.setEnabled(false);
                final int pos = meaning.getSelectedItemPosition();
                final String label = pos <= 0 ? "" : meanings.get(pos);
                try {
                    enqueueQuote(a, q, quoteKey, comment.getText().toString(), label);
                    dialog.dismiss();
                    Toast.makeText(a, R.string.trilium_queued, Toast.LENGTH_SHORT).show();
                    TriliumWorker.start(a);
                } catch (Exception e) {
                    LOG.e(e);
                    save.setEnabled(true);
                    Toast.makeText(a, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
                }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                    a.startActivity(new Intent(a, TriliumSettingsActivity.class)));
            change.setOnClickListener(v -> bookDialog(a, q, refresh));
            // back from the settings: what they changed shows here
            dialog.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(focus -> {
                if (focus) {
                    refresh.run();
                }
            });
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    static String targetPath(final Context c, final Quote q) {
        final TriliumConfig config = TriliumConfig.load(c);
        final JSONObject b = book(c, q.bookKey);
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

    static JSONObject baseOp(final Context c, final TriliumConfig config, final String bookKey, final JSONObject b)
            throws Exception {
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

    /** Save: the whole entry, with where it goes, written to the queue on the device. */
    static void enqueueQuote(final Context c, final Quote q, final String quoteKey, final String comment,
                             final String label) throws Exception {
        final TriliumConfig config = TriliumConfig.load(c);
        final JSONObject b = book(c, q.bookKey);
        final JSONObject op = baseOp(c, config, q.bookKey, b == null ? new JSONObject() : b);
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
        final TriliumStore store = TriliumConfig.store(c);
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

    // ---- small views ----

    static LinearLayout column(final Context c) {
        final LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        final int p = Dips.dpToPx(16);
        l.setPadding(p, Dips.dpToPx(8), p, 0);
        return l;
    }

    static View scroll(final Context c, final View v) {
        final android.widget.ScrollView s = new android.widget.ScrollView(c);
        s.addView(v);
        return s;
    }

    static View pad(final Context c, final View v) {
        final LinearLayout l = column(c);
        l.addView(v);
        return l;
    }

    static TextView label(final Context c, final String text) {
        final TextView t = new TextView(c);
        t.setText(text);
        t.setPadding(0, Dips.dpToPx(8), 0, Dips.dpToPx(2));
        return t;
    }

    static EditText edit(final Context c, final String hint) {
        final EditText e = new EditText(c);
        e.setHint(hint);
        e.setSingleLine(true);
        return e;
    }

    private static String nn(final String s) {
        return s == null ? "" : s;
    }
}
