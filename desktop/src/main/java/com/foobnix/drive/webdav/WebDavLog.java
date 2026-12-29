package com.foobnix.drive.webdav;

/** The desktop's WebDavLog: the app's own sends to Android's log; here it is the standard error. */
final class WebDavLog {

    static boolean toStdout;

    private WebDavLog() {
    }

    static void d(Object... args) {
        if (toStdout || System.getenv("LIBRERA_DESKTOP_DEBUG") != null) {
            System.err.println("WebDAV " + java.util.Arrays.toString(args));
        }
    }

    static void e(Throwable e) {
        System.err.println("WebDAV " + e);
    }
}
