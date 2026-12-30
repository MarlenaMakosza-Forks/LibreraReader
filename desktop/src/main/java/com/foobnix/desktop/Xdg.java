package com.foobnix.desktop;

import java.io.File;

/**
 * Where the desktop build keeps its things: a profile of its own under the XDG folders, apart from
 * any other Librera. LIBRERA_DESKTOP_HOME puts all of it in one folder instead (tests).
 */
public final class Xdg {

    public static final String APP = "librera-desktop-dev";

    private Xdg() {
    }

    private static File base(final String env, final String fallback) {
        final String home = System.getenv("LIBRERA_DESKTOP_HOME");
        if (home != null && !home.isEmpty()) {
            return new File(home, env.equals("XDG_CONFIG_HOME") ? "config" : env.equals("XDG_DATA_HOME") ? "data" : "run");
        }
        final String v = System.getenv(env);
        final File dir = v != null && v.startsWith("/") ? new File(v, APP) : new File(home(), fallback + "/" + APP);
        return dir;
    }

    /** Settings: the reader's and TriliumNext's (never the token). */
    public static File config() {
        return mk(base("XDG_CONFIG_HOME", ".config"));
    }

    /** The library, positions, marks and the queue of quotes. */
    public static File data() {
        return mk(base("XDG_DATA_HOME", ".local/share"));
    }

    /** The socket a second start hands its file to the running window through. */
    public static File runtime() {
        final String home = System.getenv("LIBRERA_DESKTOP_HOME");
        final String run = System.getenv("XDG_RUNTIME_DIR");
        if ((home == null || home.isEmpty()) && run != null && !run.isEmpty()) {
            return mk(new File(run, APP));
        }
        return mk(base("XDG_RUNTIME_DIR", ".cache"));
    }

    /** $HOME, as the XDG folders are defined from it; Java's user.home comes from the account database instead. */
    public static String home() {
        final String h = System.getenv("HOME");
        return h != null && h.startsWith("/") ? h : System.getProperty("user.home");
    }

    private static File mk(final File f) {
        f.mkdirs();
        return f;
    }
}
