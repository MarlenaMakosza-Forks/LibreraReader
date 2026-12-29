package com.foobnix.desktop;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * The texts: the app's own TriliumNext strings (res/values{,-pl}/trilium_strings.xml, read as they
 * are) and the desktop's (desktop/strings{,_pl}.properties), Polish when the system is Polish.
 */
public final class S {

    private static final Map<String, String> texts = new HashMap<String, String>();

    static {
        final boolean pl = "pl".equals(lang());
        load("/trilium/strings.xml");
        loadProps("/desktop/strings.properties");
        if (pl) {
            load("/trilium/strings-pl.xml");
            loadProps("/desktop/strings_pl.properties");
        }
    }

    private S() {
    }

    /** The language: the reader's choice (View › Language), Polish by default as the fork's Trilium texts. */
    static String lang() {
        final String forced = System.getenv("LIBRERA_DESKTOP_LANG");
        if (forced != null && !forced.isEmpty()) {
            return forced;
        }
        final String chosen = Library.settings().optString("lang", "pl");
        if (!"system".equals(chosen)) {
            return chosen;
        }
        for (String env : new String[]{"LC_ALL", "LC_MESSAGES", "LANG"}) {
            final String v = System.getenv(env);
            if (v != null && v.length() >= 2 && !v.startsWith("C")) {
                return v.substring(0, 2);
            }
        }
        return Locale.getDefault().getLanguage();
    }

    private static void load(final String res) {
        try (InputStream in = S.class.getResourceAsStream(res)) {
            if (in == null) {
                return;
            }
            final Document d = Jsoup.parse(in, "UTF-8", "", Parser.xmlParser());
            for (Element e : d.select("resources > string")) {
                texts.put(e.attr("name"), unescape(e.text()));
            }
            // Polish plurals here all say the same: "other" is enough
            for (Element p : d.select("resources > plurals")) {
                final Element other = p.selectFirst("item[quantity=other]");
                if (other != null) {
                    texts.put(p.attr("name"), unescape(other.text()));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void loadProps(final String res) {
        try (InputStream in = S.class.getResourceAsStream(res)) {
            if (in == null) {
                return;
            }
            final Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String k : p.stringPropertyNames()) {
                texts.put(k, p.getProperty(k));
            }
        } catch (Exception ignored) {
        }
    }

    private static String unescape(final String s) {
        return s.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n");
    }

    /** The text, with Android placeholders (%1$s, %d) filled in. */
    public static String t(final String key, final Object... args) {
        final String s = texts.getOrDefault(key, key);
        return args.length == 0 ? s : String.format(s, args);
    }
}
