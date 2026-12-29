package com.foobnix.drive.webdav;

import com.foobnix.desktop.LibreraFolder;
import com.foobnix.desktop.S;
import com.foobnix.desktop.Xdg;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Runs the phone's WebDAV sync ({@link WebDavSync}, shared code) for the desktop's Librera folder:
 * at start, a little after the reader changed something, every ten minutes and on request. Never
 * on the window's thread: reading goes on while it runs.
 */
public final class DeskWebDav {

    static final long AFTER_CHANGE_S = 20, EVERY_MIN = 10;

    private static final ScheduledExecutorService runner = Executors.newSingleThreadScheduledExecutor(r -> {
        final Thread t = new Thread(r, "WebDAV sync");
        t.setDaemon(true);
        return t;
    });
    private static final List<java.util.function.Consumer<Boolean>> listeners = new CopyOnWriteArrayList<java.util.function.Consumer<Boolean>>();
    private static ScheduledFuture<?> pending;
    private static volatile String status = "";
    private static volatile boolean started;
    private static volatile boolean running;

    private DeskWebDav() {
    }

    static File stateFile() {
        return new File(Xdg.data(), "webdav-sync-state.json");
    }

    /** Told on the sync's thread: true after a sync that changed files here, false when only the status changed. */
    public static void listen(final java.util.function.Consumer<Boolean> r) {
        listeners.add(r);
    }

    public static String status() {
        return status;
    }

    public static boolean isConfigured() {
        return WebDavAccount.get() != null;
    }

    /** At start: now, then every ten minutes. */
    public static synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        runner.scheduleWithFixedDelay(DeskWebDav::syncQuietly, 2, EVERY_MIN * 60, TimeUnit.SECONDS);
    }

    /** Something in the Librera folder changed here: synced a little later, many changes at once. */
    public static synchronized void changed() {
        if (!started) {
            return;
        }
        if (pending != null) {
            pending.cancel(false);
        }
        pending = runner.schedule(DeskWebDav::syncQuietly, AFTER_CHANGE_S, TimeUnit.SECONDS);
    }

    public static void syncNow() {
        runner.execute(DeskWebDav::syncQuietly);
    }

    private static void syncQuietly() {
        final WebDavAccount account = WebDavAccount.get();
        if (account == null) {
            setStatus("");
            return;
        }
        if (account.password.isEmpty()) {
            setStatus(S.t("sync_no_password"));
            return;
        }
        running = true;
        setStatus(S.t("sync_running"));
        final boolean[] changed = {false};
        try {
            final File localRoot = LibreraFolder.root();
            localRoot.mkdirs();
            WebDavSync.sync(account.rootClient(), account.libreraClient(), account.isNextcloud, stateFile(),
                    account.davRoot + "|" + account.user + "|" + localRoot.getAbsolutePath(), localRoot, new WebDavSync.Hooks() {
                        @Override public void log(String text) {
                            DeskWebDav.log(text);
                        }

                        @Override public void downloaded(File file) {
                        }

                        @Override public void localChanged() {
                            changed[0] = true;
                        }
                    });
            setStatus(S.t("sync_ok", new SimpleDateFormat("HH:mm").format(new Date())));
        } catch (WebDavClient.HttpException e) {
            setStatus(e.code == 401 ? S.t("sync_auth") : S.t("sync_failed", e.getMessage()));
        } catch (Exception e) {
            setStatus(S.t("sync_failed", String.valueOf(e.getMessage())));
        } finally {
            running = false;
        }
        if (changed[0]) {
            for (java.util.function.Consumer<Boolean> r : listeners) {
                r.accept(true);
            }
        }
    }

    /** At quit: what changed here goes up now, waiting at most this long. */
    public static void syncBeforeQuit(final long seconds) {
        if (!isConfigured()) {
            return;
        }
        try {
            runner.submit(DeskWebDav::syncQuietly).get(seconds, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    public static boolean isRunning() {
        return running;
    }

    private static void setStatus(final String s) {
        status = s;
        for (java.util.function.Consumer<Boolean> r : listeners) {
            r.accept(false);
        }
    }

    /** The sync's own log, as GFile.debug keeps it on the phone: what was sent and fetched. */
    static synchronized void log(final String text) {
        final File f = new File(Xdg.data(), "webdav.log");
        if (f.length() > 512 * 1024) {
            f.delete();
        }
        try (FileWriter w = new FileWriter(f, true)) {
            w.write(text);
        } catch (Exception ignored) {
        }
    }
}
