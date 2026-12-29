package com.foobnix.trilium;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * The secrets - the ETAPI token, the WebDAV password - in the desktop's Secret Service (KWallet's
 * ksecretd on KDE) through libsecret's secret-tool: a secret goes in on standard input and comes
 * back on standard output, never on a command line another user could read. With no Secret
 * Service it is held for the session only, and asked for again on the next start. It is never
 * written to a file, a log or an export.
 */
public final class DeskSecrets {

    public static final String TRILIUM = "trilium-etapi";
    public static final String WEBDAV = "webdav";

    private static final Map<String, String> cached = new ConcurrentHashMap<String, String>();
    private static volatile boolean sessionOnly;
    private static Boolean available;

    private DeskSecrets() {
    }

    private static String[] attrs(final String service) {
        return new String[]{"application", com.foobnix.desktop.Xdg.APP, "service", service};
    }

    /** Whether a Secret Service answers; false means secrets live only for this session. */
    public static synchronized boolean available() {
        if (available == null) {
            if (System.getenv("LIBRERA_DESKTOP_NO_SECRETS") != null) {
                available = false;
            } else {
                // a lookup of nothing: no output on stderr means the service answered (search would
                // print what it finds there, the secret included)
                final String[] r = run(null, "lookup", "application", com.foobnix.desktop.Xdg.APP, "probe", "none");
                available = r != null && r[2].trim().isEmpty();
            }
        }
        return available;
    }

    public static boolean isSessionOnly() {
        return sessionOnly || !available();
    }

    /** The ETAPI token, or "" when there is none. */
    public static String get() {
        return get(TRILIUM);
    }

    /** A service's secret, or "" when there is none. */
    public static String get(final String service) {
        String t = cached.get(service);
        if (t != null) {
            return t;
        }
        t = "";
        if (available()) {
            final String[] r = run(null, "lookup", attrs(service));
            if (r != null && "0".equals(r[0])) {
                t = r[1].trim();
            }
        }
        if (!t.isEmpty()) {
            cached.put(service, t); // an empty answer is asked again: the wallet may open later
        }
        return t;
    }

    /** Keeps the token; false when it could be kept for this session only. */
    public static boolean set(final String token) {
        return set(TRILIUM, "Librera Desktop Dev: TriliumNext ETAPI", token);
    }

    /** Keeps a secret ("" removes it); false when it could be kept for this session only. */
    public static boolean set(final String service, final String label, final String value) {
        final String t = value == null ? "" : value.trim();
        cached.put(service, t);
        if (!available()) {
            sessionOnly = true;
            return false;
        }
        final String[] r;
        if (t.isEmpty()) {
            r = run(null, "clear", attrs(service));
        } else {
            final List<String> args = new ArrayList<String>();
            args.add("--label=" + label);
            args.addAll(Arrays.asList(attrs(service)));
            r = run(t, "store", args.toArray(new String[0]));
        }
        sessionOnly = r == null || !"0".equals(r[0]);
        return !sessionOnly;
    }

    /** {exit code, stdout, stderr}, or null when secret-tool is not there. */
    private static String[] run(final String stdin, final String command, final String... args) {
        final List<String> cmd = new ArrayList<String>();
        cmd.add("secret-tool");
        cmd.add(command);
        cmd.addAll(Arrays.asList(args));
        try {
            final Process p = new ProcessBuilder(cmd).start();
            try (OutputStream in = p.getOutputStream()) {
                if (stdin != null) {
                    in.write(stdin.getBytes(StandardCharsets.UTF_8));
                }
            }
            final String out = read(p.getInputStream());
            final String err = read(p.getErrorStream());
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return new String[]{"" + p.exitValue(), out, err};
        } catch (Exception e) {
            return null;
        }
    }

    private static String read(final InputStream in) throws java.io.IOException {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();
        in.transferTo(b);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
