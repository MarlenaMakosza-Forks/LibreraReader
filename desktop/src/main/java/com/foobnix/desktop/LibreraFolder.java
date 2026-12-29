package com.foobnix.desktop;

import org.json.JSONObject;

import java.io.File;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * The Librera folder as the phone keeps it - and as WebDAV mirrors it between devices:
 *
 * <pre>
 * Librera/Books/                         books the phone put there
 * Librera/profile.NAME/device.MODEL/     one folder per device, written only by that device
 *     app-Progress.json   {"book.epub": {"p":0.42, "pt":"page text", "t":time, ...}}   (AppBook)
 *     app-Bookmarks.json  {"time": {"path","text","pt","p","t","isF"}}                (AppBookmark)
 *     app-Annotations.json {"time": {"path","t","type","color","text","page","p","rects","cfi","pt"}} (AppAnnotation)
 * </pre>
 *
 * Books are matched by file name, the position is the newest record of all devices (SharedBooks),
 * marks and bookmarks are the union of every device's files, and a removal takes the mark out of
 * every file holding it (BookmarksData.removeEverywhere). Fields the desktop adds to its own
 * records (its exact EPUB anchors) are names the phone does not know, which it keeps and ignores.
 */
public final class LibreraFolder {

    public static final String PROGRESS = "app-Progress.json";
    public static final String BOOKMARKS = "app-Bookmarks.json";
    public static final String ANNOTATIONS = "app-Annotations.json";
    /** SharedBooks.CLOCK_TOLERANCE: a record stamped further ahead than this is a wrong clock. */
    static final long CLOCK_TOLERANCE = 24L * 60 * 60 * 1000;

    public final File root;
    public final File profile;
    public final File device;

    public LibreraFolder(final File root, final String profileName, final String deviceName) {
        this.root = root;
        this.profile = new File(root, "profile." + profileName);
        this.device = new File(profile, "device." + deviceName.replace(" ", "_"));
    }

    /** This desktop's folder: Librera under the profile's data, the profile chosen in the settings. */
    public static LibreraFolder get() {
        final JSONObject s = Library.settings();
        return new LibreraFolder(root(), s.optString("libreraProfile", "Librera"), s.optString("libreraDevice", defaultDevice()));
    }

    public static File root() {
        return new File(Xdg.data(), "Librera");
    }

    static String defaultDevice() {
        String host = System.getenv("HOSTNAME");
        try {
            if (host == null || host.isEmpty()) {
                host = InetAddress.getLocalHost().getHostName();
            }
        } catch (Exception e) {
            host = "PC";
        }
        return "Librera_Desktop_" + host.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    /** The profiles there are in the folder, for choosing the phone's. */
    public List<String> profiles() {
        final List<String> out = new ArrayList<String>();
        final File[] dirs = root.listFiles(f -> f.isDirectory() && f.getName().startsWith("profile."));
        for (int i = 0; dirs != null && i < dirs.length; i++) {
            out.add(dirs[i].getName().substring("profile.".length()));
        }
        return out;
    }

    public File books() {
        return new File(root, "Books");
    }

    /** Every device's file of this name, this device's first (AppProfile.getAllFiles). */
    List<File> files(final String name) {
        final List<File> out = new ArrayList<File>();
        final File own = new File(device, name);
        if (own.isFile()) {
            out.add(own);
        }
        final File[] dirs = profile.listFiles(f -> f.isDirectory() && f.getName().startsWith("device."));
        for (int i = 0; dirs != null && i < dirs.length; i++) {
            final File f = new File(dirs[i], name);
            if (f.isFile() && !f.equals(own)) {
                out.add(f);
            }
        }
        return out;
    }

    /** The name a book is filed under on every device (ExtUtils.getFileName). */
    public static String key(final File book) {
        return book.getName();
    }

    static String nameOf(final String path) {
        if (path == null) {
            return "";
        }
        final int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    // ---- progress ----

    /** This device's record for the book: where it is, as the phone would have written it. */
    public synchronized void writeProgress(final File book, final int page0, final int pages, final String pt) {
        if (pages <= 0) {
            return;
        }
        final File f = new File(device, PROGRESS);
        final JSONObject all = Json.read(f);
        final JSONObject rec = all.optJSONObject(key(book)) == null ? new JSONObject() : all.optJSONObject(key(book));
        final float p = (float) (page0 + 1) / pages; // MyMath.percent(page, pages)
        if (rec.optDouble("p", -1) == p && pt != null && pt.equals(rec.optString("pt"))) {
            return; // the same place: no write, no sync
        }
        if (!rec.has("z")) {
            rec.put("z", 100);
        }
        rec.put("p", p);
        rec.put("pt", pt == null ? "" : pt);
        rec.put("pc", pages);
        rec.put("t", System.currentTimeMillis());
        rec.remove("cfi");
        all.put(key(book), rec);
        write(f, all);
    }

    /** The newest record of the book on any device (SharedBooks.newestRecord); null when none. */
    public JSONObject newestProgress(final File book) {
        JSONObject best = null;
        final long now = System.currentTimeMillis();
        for (File f : files(PROGRESS)) {
            final JSONObject rec = Json.read(f).optJSONObject(key(book));
            if (rec == null || rec.optLong("t") > now + CLOCK_TOLERANCE) {
                continue;
            }
            if (best == null || rec.optLong("t") > best.optLong("t")) {
                best = new JSONObject(rec.toString());
                best.put("_device", f.getParentFile().getName());
                best.put("_own", f.getParentFile().equals(device));
            }
        }
        return best;
    }

    /** The pages the book has in another device's layout (its progress record's pc), 0 when unknown. */
    public int otherDevicesPages(final File book) {
        int pages = 0;
        for (File f : files(PROGRESS)) {
            if (!f.getParentFile().equals(device)) {
                final JSONObject rec = Json.read(f).optJSONObject(key(book));
                if (rec != null) {
                    pages = Math.max(pages, rec.optInt("pc"));
                }
            }
        }
        return pages;
    }

    /** AppBook.getCurrentPage: the 0-based page a percentage stands for in a book of this many pages. */
    public static int pageOf(final float p, final int pages) {
        if (p >= 2 && p == Math.rint(p)) {
            return Math.max(0, Math.min(Math.round(p), pages) - 1); // an old page number
        }
        int page = Math.round(pages * p);
        return Math.max(0, Math.min(pages - 1, page > 0 ? page - 1 : page));
    }

    // ---- bookmarks and marks ----

    /** Every record of this book in every device's file, each once, oldest first; "_file" says whose. */
    public List<JSONObject> records(final String name, final File book) {
        final List<JSONObject> out = new ArrayList<JSONObject>();
        final Set<Long> seen = new HashSet<Long>();
        for (File f : files(name)) {
            final JSONObject all = Json.read(f);
            final Iterator<String> keys = all.keys();
            while (keys.hasNext()) {
                final JSONObject r = all.optJSONObject(keys.next());
                if (r == null || !key(book).equals(nameOf(r.optString("path"))) || !seen.add(r.optLong("t"))) {
                    continue;
                }
                r.put("_file", f.getPath());
                out.add(r);
            }
        }
        out.sort((a, b) -> Long.compare(a.optLong("t"), b.optLong("t")));
        return out;
    }

    /** Adds or replaces a record (by its "t"), in the file it came from or this device's. */
    public synchronized void put(final String name, final JSONObject record) {
        final File f = record.has("_file") ? new File(record.optString("_file")) : new File(device, name);
        final JSONObject all = Json.read(f);
        final JSONObject clean = new JSONObject(record.toString());
        clean.remove("_file");
        all.put("" + record.optLong("t"), clean);
        write(f, all);
        record.put("_file", f.getPath());
    }

    /** Takes a record out of every device's file that holds it for this book. */
    public synchronized void remove(final String name, final JSONObject record) {
        final String k = "" + record.optLong("t");
        final String book = nameOf(record.optString("path"));
        for (File f : files(name)) {
            final JSONObject all = Json.read(f);
            final JSONObject there = all.optJSONObject(k);
            if (there != null && book.equals(nameOf(there.optString("path")))) {
                all.remove(k);
                write(f, all);
            }
        }
    }

    private static void write(final File f, final JSONObject o) {
        try {
            f.getParentFile().mkdirs();
            Json.write(f, o);
            com.foobnix.drive.webdav.DeskWebDav.changed();
        } catch (Exception e) {
            System.err.println("Librera folder: " + e.getMessage());
        }
    }
}
