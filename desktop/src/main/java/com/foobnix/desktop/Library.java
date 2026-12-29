package com.foobnix.desktop;

import com.foobnix.trilium.TriliumNotes;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The library: recently read books, the folders the reader added, and per book where reading
 * stopped, its bookmarks and highlights. All of it in the profile's data folder.
 */
public final class Library {

    public static final String[] FORMATS = {".pdf", ".epub", ".xps", ".oxps", ".cbz", ".fb2", ".mobi", ".xhtml", ".html", ".htm", ".txt", ".md"};

    private Library() {
    }

    public static boolean isBook(final File f) {
        final String n = f.getName().toLowerCase(Locale.ROOT);
        for (String ext : FORMATS) {
            if (n.endsWith(ext)) {
                return f.isFile();
            }
        }
        return false;
    }

    static File libFile() {
        return new File(Xdg.data(), "library.json");
    }

    public static synchronized JSONObject lib() {
        return Json.read(libFile());
    }

    public static synchronized void saveLib(final JSONObject o) {
        try {
            Json.write(libFile(), o);
        } catch (Exception e) {
            System.err.println("library: " + e.getMessage());
        }
    }

    /** The recent books, newest first; each {path, title, author, opened, percent}. */
    public static List<JSONObject> recent() {
        final List<JSONObject> out = new ArrayList<JSONObject>();
        final JSONArray a = lib().optJSONArray("recent");
        for (int i = 0; a != null && i < a.length(); i++) {
            out.add(a.optJSONObject(i));
        }
        return out;
    }

    public static synchronized void touch(final File f, final String title, final String author, final float percent) {
        final JSONObject lib = lib();
        final JSONArray old = lib.optJSONArray("recent") == null ? new JSONArray() : lib.optJSONArray("recent");
        final JSONArray now = new JSONArray();
        final JSONObject me = new JSONObject();
        me.put("path", f.getAbsolutePath());
        me.put("title", title);
        me.put("author", author);
        me.put("opened", System.currentTimeMillis());
        me.put("percent", percent);
        now.put(me);
        for (int i = 0; i < old.length() && now.length() < 200; i++) {
            if (!f.getAbsolutePath().equals(old.optJSONObject(i).optString("path"))) {
                now.put(old.optJSONObject(i));
            }
        }
        lib.put("recent", now);
        saveLib(lib);
    }

    public static synchronized void forget(final String path) {
        final JSONObject lib = lib();
        final JSONArray old = lib.optJSONArray("recent") == null ? new JSONArray() : lib.optJSONArray("recent");
        final JSONArray now = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            if (!path.equals(old.optJSONObject(i).optString("path"))) {
                now.put(old.optJSONObject(i));
            }
        }
        lib.put("recent", now);
        saveLib(lib);
    }

    public static List<String> folders() {
        final List<String> out = new ArrayList<String>();
        final JSONArray a = lib().optJSONArray("folders");
        for (int i = 0; a != null && i < a.length(); i++) {
            out.add(a.optString(i));
        }
        return out;
    }

    public static synchronized void setFolders(final List<String> folders) {
        final JSONObject lib = lib();
        lib.put("folders", new JSONArray(folders));
        saveLib(lib);
    }

    /** The books in the folders, found anew (sub-folders too, hidden ones left out). */
    public static List<File> scan() {
        final List<File> out = new ArrayList<File>();
        for (String f : folders()) {
            scan(new File(f), out, 0);
        }
        // the books the phone put in the synced Librera folder
        scan(LibreraFolder.get().books(), out, 0);
        out.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return out;
    }

    private static void scan(final File dir, final List<File> out, final int depth) {
        final File[] files = dir.listFiles();
        if (files == null || depth > 12) {
            return;
        }
        for (File f : files) {
            if (f.getName().startsWith(".")) {
                continue;
            }
            if (f.isDirectory()) {
                scan(f, out, depth + 1);
            } else if (isBook(f)) {
                out.add(f);
            }
        }
    }

    // ---- one book ----

    static File stateFile(final File book) {
        return new File(Xdg.data(), "books/" + TriliumNotes.sha256(book.getAbsolutePath()).substring(0, 32) + ".json");
    }

    public static JSONObject state(final File book) {
        final JSONObject o = Json.read(stateFile(book));
        o.put("path", book.getAbsolutePath());
        if (!o.has("bookmarks")) {
            o.put("bookmarks", new JSONArray());
        }
        if (!o.has("marks")) {
            o.put("marks", new JSONArray());
        }
        return o;
    }

    public static void saveState(final File book, final JSONObject state) {
        try {
            Json.write(stateFile(book), state);
        } catch (Exception e) {
            System.err.println("book state: " + e.getMessage());
        }
    }

    // ---- the reader's settings ----

    static File settingsFile() {
        return new File(Xdg.config(), "settings.json");
    }

    public static JSONObject settings() {
        return Json.read(settingsFile());
    }

    public static void saveSettings(final JSONObject o) {
        try {
            Json.write(settingsFile(), o);
        } catch (Exception e) {
            System.err.println("settings: " + e.getMessage());
        }
    }
}
