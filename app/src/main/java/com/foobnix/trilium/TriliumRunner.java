package com.foobnix.trilium;

import com.foobnix.trilium.TriliumClient.TriliumException;

import org.json.JSONObject;

import java.io.IOException;

/**
 * Empties the queue, oldest first, into the server it is configured for now.
 *
 * Plain Java, run by {@link TriliumWorker} on the device and by the JVM tests against a real server.
 */
public class TriliumRunner {

    public static final String TABLE_QUOTES = "quotes";
    public static final String TABLE_BOOKS = "books";

    public static final String STATUS_QUEUED = "queued";
    public static final String STATUS_BLOCKED = "blocked";
    public static final String STATUS_OTHER_SERVER = "otherServer";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_SAVED = "saved";

    public static class Outcome {
        public int sent;
        /** No answer, or the server failed: try again later, with the queue as it is. */
        public boolean retryLater;
        /** Token or TLS refused: no point trying until the settings change or Retry is pressed. */
        public TriliumClient.Kind stoppedBy;
        public String message = "";
    }

    public interface Listener {
        void onSaved(JSONObject op, JSONObject result);
    }

    public static Outcome run(final TriliumStore store, final String server, final TriliumClient client,
                              final Listener listener) {
        final Outcome out = new Outcome();
        final TriliumSync sync = new TriliumSync(client);
        for (JSONObject op : store.pending()) {
            final String status = op.optString("status");
            if (!STATUS_QUEUED.equals(status) && !STATUS_OTHER_SERVER.equals(status)) {
                continue; // blocked or failed: waits for the reader (Retry resets them)
            }
            // A quote meant for another server stays queued for it, and is never sent to this one
            if (!server.equals(op.optString("server"))) {
                mark(store, op, STATUS_OTHER_SERVER, "Wpis dla innego serwera: " + op.optString("server"));
                continue;
            }
            try {
                final JSONObject result = sync.process(op);
                remember(store, op, result);
                store.remove(op);
                out.sent++;
                if (listener != null) {
                    listener.onSaved(op, result);
                }
            } catch (TriliumSync.Blocked b) {
                TriliumSync.put(op, "reason", b.reason);
                if (b.candidates != null) {
                    TriliumSync.put(op, "candidates", b.candidates);
                }
                mark(store, op, STATUS_BLOCKED, b.getMessage());
            } catch (TriliumException e) {
                switch (e.kind) {
                    case OFFLINE:
                    case SERVER:
                    case NOT_FOUND:
                        out.retryLater = true;
                        out.message = e.getMessage();
                        mark(store, op, STATUS_QUEUED, e.getMessage());
                        return out;
                    case AUTH:
                    case TLS:
                        out.stoppedBy = e.kind;
                        out.message = e.getMessage();
                        mark(store, op, STATUS_QUEUED, e.getMessage());
                        return out;
                    default:
                        mark(store, op, STATUS_FAILED, e.getMessage());
                }
            } catch (IOException | RuntimeException e) {
                out.retryLater = true;
                out.message = String.valueOf(e.getMessage());
                return out;
            }
        }
        return out;
    }

    private static void mark(final TriliumStore store, final JSONObject op, final String status, final String message) {
        TriliumSync.put(op, "status", status);
        TriliumSync.put(op, "error", message == null ? "" : message);
        TriliumSync.put(op, "attempts", op.optInt("attempts") + 1);
        try {
            store.update(op);
        } catch (IOException ignored) {
        }
    }

    /** Blocked, failed and other-server entries are tried again. */
    public static void resetBlocked(final TriliumStore store) {
        for (JSONObject op : store.pending()) {
            if (!STATUS_QUEUED.equals(op.optString("status"))) {
                TriliumSync.put(op, "status", STATUS_QUEUED);
                try {
                    store.update(op);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void remember(final TriliumStore store, final JSONObject op, final JSONObject result) {
        try {
            final JSONObject book = op.optJSONObject("book");
            final JSONObject b = new JSONObject();
            TriliumSync.put(b, "bookNoteId", result.optString("bookNoteId"));
            if (result.has("categoryNoteId")) {
                TriliumSync.put(b, "categoryNoteId", result.optString("categoryNoteId"));
            }
            if (book != null) {
                store.merge(TABLE_BOOKS, book.optString("key"), b);
            }
            if (result.has("quoteNoteId")) {
                final JSONObject q = new JSONObject();
                TriliumSync.put(q, "status", STATUS_SAVED);
                TriliumSync.put(q, "noteId", result.optString("quoteNoteId"));
                store.merge(TABLE_QUOTES, op.optString("quoteKey"), q);
            }
        } catch (IOException ignored) {
        }
    }
}
