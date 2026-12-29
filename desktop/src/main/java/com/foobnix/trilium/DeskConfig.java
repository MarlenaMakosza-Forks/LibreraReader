package com.foobnix.trilium;

import com.foobnix.desktop.Json;
import com.foobnix.desktop.Xdg;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The TriliumNext settings on the desktop: {@link TriliumConfig}'s fields and defaults, kept in
 * the profile's config folder. The token is never in this file: it is in the Secret Service
 * (KWallet on KDE), or only in memory for the session when there is none ({@link DeskSecrets}).
 */
public class DeskConfig {

    public String server = "";
    public String parentId = "";
    public String parentTitle = "";
    public String parentPath = "";
    public String caPem = "";
    public final List<String> categories = new ArrayList<String>();
    public final Map<String, String> meanings = new LinkedHashMap<String, String>();

    static File file() {
        return new File(Xdg.config(), "trilium.json");
    }

    public static DeskConfig load() {
        final JSONObject o = Json.read(file());
        final DeskConfig t = new DeskConfig();
        t.server = o.optString("server");
        t.parentId = o.optString("parentId");
        t.parentTitle = o.optString("parentTitle");
        t.parentPath = o.optString("parentPath");
        t.caPem = o.optString("caPem");
        final JSONArray cats = o.optJSONArray("categories");
        for (int i = 0; cats != null && i < cats.length(); i++) {
            t.categories.add(cats.optString(i));
        }
        final JSONObject m = o.optJSONObject("meanings") == null ? new JSONObject() : o.optJSONObject("meanings");
        for (String[] d : DEFAULT_MEANINGS) {
            t.meanings.put(d[0], m.has(d[0]) ? m.optString(d[0]) : d[1]);
        }
        return t;
    }

    /** TriliumConfig.DEFAULT_MEANINGS, Librera's palette with the meanings it starts with. */
    public static final String[][] DEFAULT_MEANINGS = {
            {"#FFEB3B", "Ważna wiedza"},
            {"#76FF03", "Do zastosowania"},
            {"#E53935", "Nie zgadzam się"},
            {"#40C4FF", "Do zweryfikowania"},
            {"#AA00FF", "Eksperyment lub Digital Garden"},
            {"#FF4081", ""},
            {"#FF9100", ""},
            {"#000000", ""},
    };

    public void save() throws Exception {
        final JSONObject o = new JSONObject();
        o.put("server", server.trim());
        o.put("parentId", parentId.trim());
        o.put("parentTitle", parentTitle);
        o.put("parentPath", parentPath);
        o.put("caPem", caPem);
        o.put("categories", new JSONArray(categories));
        o.put("meanings", new JSONObject(meanings));
        Json.write(file(), o);
    }

    public String normalizedServer() {
        return TriliumClient.normalizeServer(server);
    }

    public boolean isReady() {
        return server.trim().length() > 0 && parentId.trim().length() > 0 && DeskSecrets.get().length() > 0;
    }

    public String meaningOf(final String color) {
        if (color == null) {
            return "";
        }
        for (Map.Entry<String, String> e : meanings.entrySet()) {
            if (e.getKey().equalsIgnoreCase(color.trim())) {
                return e.getValue();
            }
        }
        return "";
    }

    public static TriliumStore store() {
        return new TriliumStore(new File(Xdg.data(), "trilium"));
    }

    // ---- what the background sender found: memory only, as it is gone on the next start anyway ----

    private static volatile String stop = "";

    public static String getStop() {
        return stop;
    }

    public static void setStop(final String reason) {
        stop = reason == null ? "" : reason;
    }
}
