package com.foobnix.trilium;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The TriliumNext settings.
 *
 * Kept in preferences of their own, as the WebDAV account is: not in AppState, which the settings
 * export carries, nor in the Librera folder, which WebDAV and Drive sync. The token is encrypted
 * with a key held by the Android Keystore, which never leaves the device; a copy of the
 * preferences (a backup, another phone) holds only ciphertext nothing can open.
 */
public class TriliumConfig {

    private static final String PREFS = "TriliumNext";
    private static final String KEY_ALIAS = "librera_trilium_token";

    /** Librera's own palette (AppState.ANNOTATION_COLORS), with the meanings it starts with. */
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

    public String server = "";
    public String parentId = "";
    public String parentTitle = "";
    public String parentPath = "";
    public String caPem = "";
    public final List<String> categories = new ArrayList<String>();
    /** "#RRGGBB" → meaning; an empty meaning is a colour that gives no label. */
    public final Map<String, String> meanings = new LinkedHashMap<String, String>();

    private static SharedPreferences sp(final Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static TriliumConfig load(final Context c) {
        final SharedPreferences sp = sp(c);
        final TriliumConfig t = new TriliumConfig();
        t.server = sp.getString("server", "");
        t.parentId = sp.getString("parentId", "");
        t.parentTitle = sp.getString("parentTitle", "");
        t.parentPath = sp.getString("parentPath", "");
        t.caPem = sp.getString("caPem", "");
        try {
            final JSONArray cats = new JSONArray(sp.getString("categories", "[]"));
            for (int i = 0; i < cats.length(); i++) {
                t.categories.add(cats.getString(i));
            }
            final JSONObject m = new JSONObject(sp.getString("meanings", "{}"));
            for (String[] d : DEFAULT_MEANINGS) {
                t.meanings.put(d[0], m.has(d[0]) ? m.getString(d[0]) : d[1]);
            }
        } catch (Exception ignored) {
        }
        return t;
    }

    public void save(final Context c) {
        sp(c).edit()
                .putString("server", server.trim())
                .putString("parentId", parentId.trim())
                .putString("parentTitle", parentTitle)
                .putString("parentPath", parentPath)
                .putString("caPem", caPem)
                .putString("categories", new JSONArray(categories).toString())
                .putString("meanings", new JSONObject(meanings).toString())
                .apply();
    }

    public String normalizedServer() {
        return TriliumClient.normalizeServer(server);
    }

    public boolean isReady(final Context c) {
        return server.trim().length() > 0 && parentId.trim().length() > 0 && hasToken(c);
    }

    /** The meaning of a mark's colour, "" when it has none. */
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

    // ---- the token ----

    public static boolean hasToken(final Context c) {
        return sp(c).getString("token", "").length() > 0;
    }

    public static void setToken(final Context c, final String token) throws Exception {
        if (token == null || token.trim().isEmpty()) {
            sp(c).edit().remove("token").apply();
            return;
        }
        final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        final byte[] iv = cipher.getIV();
        final byte[] enc = cipher.doFinal(token.trim().getBytes(StandardCharsets.UTF_8));
        final byte[] all = new byte[iv.length + enc.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(enc, 0, all, iv.length, enc.length);
        sp(c).edit().putString("token", Base64.encodeToString(all, Base64.NO_WRAP)).commit();
    }

    /** The token, or "" when there is none or it cannot be opened on this device. */
    public static String getToken(final Context c) {
        final String stored = sp(c).getString("token", "");
        if (stored.isEmpty()) {
            return "";
        }
        try {
            final byte[] all = Base64.decode(stored, Base64.NO_WRAP);
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
            return new String(cipher.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static SecretKey key() throws Exception {
        final KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        final KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    // ---- what the background sender found ----

    /** Why the queue is not moving, "" when it is. */
    public static String getStop(final Context c) {
        return sp(c).getString("stop", "");
    }

    public static void setStop(final Context c, final String reason) {
        sp(c).edit().putString("stop", reason == null ? "" : reason).apply();
    }

    public static TriliumStore store(final Context c) {
        return new TriliumStore(new java.io.File(c.getFilesDir(), "trilium"));
    }
}
