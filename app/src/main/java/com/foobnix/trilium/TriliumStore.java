package com.foobnix.trilium;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What the integration keeps on the device, in the app's private files (never the Librera folder,
 * which is synced): the queue of operations, one file each, and what is known about books and
 * quotes already sent.
 *
 * Every write goes to a temporary file that is synced to disk and then renamed over the old one, so
 * a quote whose Save returned is on disk even if the app is killed the next moment.
 */
public class TriliumStore {

    private final File dir;
    private final File ops;
    private static long lastSeq;

    public TriliumStore(final File dir) {
        this.dir = dir;
        this.ops = new File(dir, "queue");
        ops.mkdirs();
    }

    // ---- the queue ----

    /** Adds an operation; the order they were added in is the order they are sent in. */
    public synchronized void enqueue(final JSONObject op) throws IOException {
        long seq = System.currentTimeMillis();
        synchronized (TriliumStore.class) {
            seq = Math.max(seq, lastSeq + 1);
            lastSeq = seq;
        }
        TriliumSync.put(op, "seq", seq);
        TriliumSync.put(op, "status", "queued");
        write(fileOf(op), op);
    }

    public synchronized void update(final JSONObject op) throws IOException {
        final File f = fileOf(op);
        if (f.isFile()) {
            write(f, op);
        }
    }

    public synchronized void remove(final JSONObject op) {
        fileOf(op).delete();
    }

    public synchronized List<JSONObject> pending() {
        final File[] files = ops.listFiles((d, name) -> name.endsWith(".json"));
        final List<JSONObject> out = new ArrayList<JSONObject>();
        if (files == null) {
            return out;
        }
        Arrays.sort(files);
        for (File f : files) {
            final JSONObject o = read(f);
            if (o != null) {
                out.add(o);
            }
        }
        return out;
    }

    private File fileOf(final JSONObject op) {
        return new File(ops, String.format(java.util.Locale.ROOT, "%015d-%s.json", op.optLong("seq"),
                op.optString("opId").replaceAll("[^A-Za-z0-9_-]", "")));
    }

    // ---- books and quotes already known ----

    public synchronized JSONObject get(final String table, final String key) {
        final JSONObject all = read(new File(dir, table + ".json"));
        return all == null ? null : all.optJSONObject(key);
    }

    public synchronized JSONObject all(final String table) {
        final JSONObject all = read(new File(dir, table + ".json"));
        return all == null ? new JSONObject() : all;
    }

    /** Merges these fields into the record, making it when there is none. */
    public synchronized JSONObject merge(final String table, final String key, final JSONObject fields) throws IOException {
        final File f = new File(dir, table + ".json");
        JSONObject all = read(f);
        if (all == null) {
            all = new JSONObject();
        }
        JSONObject rec = all.optJSONObject(key);
        if (rec == null) {
            rec = new JSONObject();
        }
        final java.util.Iterator<String> keys = fields.keys();
        while (keys.hasNext()) {
            final String k = keys.next();
            TriliumSync.put(rec, k, fields.opt(k));
        }
        TriliumSync.put(all, key, rec);
        write(f, all);
        return rec;
    }

    // ---- files ----

    static JSONObject read(final File f) {
        if (!f.isFile()) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(f)) {
            final byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                final int r = in.read(b, off, b.length - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
            return new JSONObject(new String(b, 0, off, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    static void write(final File f, final JSONObject o) throws IOException {
        final File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("Cannot write " + f);
        }
    }
}
