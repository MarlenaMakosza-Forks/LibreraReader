package com.foobnix.trilium;

import com.foobnix.desktop.S;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Sends the queued quotes in the background: {@link TriliumWorker}'s rules on a thread of its own.
 *
 * No answer or a failing server means trying again later, at growing intervals (30 s doubling, at
 * most 30 min); a refused token or certificate stops it until the settings change or Retry is
 * pressed. Reading never waits for it: Save only writes the queue on the disk.
 */
public final class DeskWorker {

    static final long FIRST_DELAY = 30_000, MAX_DELAY = 30 * 60_000;

    private static final Object LOCK = new Object();
    private static Thread thread;
    private static boolean wake;
    private static long delay = FIRST_DELAY;
    private static final List<Consumer<String>> listeners = new CopyOnWriteArrayList<Consumer<String>>();

    private DeskWorker() {
    }

    /** Status changes and "Zapisano w Trilium: n" messages, on the sender's thread. */
    public static void listen(final Consumer<String> l) {
        listeners.add(l);
    }

    private static void tell(final String message) {
        for (Consumer<String> l : listeners) {
            l.accept(message);
        }
    }

    /** Starts sending now; what is waiting in back-off is tried at once too. */
    public static void start() {
        synchronized (LOCK) {
            wake = true;
            delay = FIRST_DELAY;
            if (thread == null) {
                thread = new Thread(DeskWorker::loop, "Trilium sender");
                thread.setDaemon(true);
                thread.start();
            }
            LOCK.notifyAll();
        }
    }

    /** Retry: blocked entries and a stopped queue are tried again. */
    public static void retry() {
        TriliumRunner.resetBlocked(DeskConfig.store());
        DeskConfig.setStop("");
        start();
    }

    private static void loop() {
        while (true) {
            long wait;
            synchronized (LOCK) {
                wake = false;
            }
            final String result = send();
            synchronized (LOCK) {
                wait = "retry".equals(result) ? delay : 0;
                if ("retry".equals(result)) {
                    delay = Math.min(MAX_DELAY, delay * 2);
                } else {
                    delay = FIRST_DELAY;
                }
                tell("");
                final long until = System.currentTimeMillis() + wait;
                // idle until woken; in back-off until then or woken
                while (!wake && (wait == 0 || System.currentTimeMillis() < until)) {
                    try {
                        LOCK.wait(wait == 0 ? 0 : Math.max(1, until - System.currentTimeMillis()));
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }
    }

    /** One run, as TriliumWorker.send: "ok", "retry" or "stopped". */
    static String send() {
        final DeskConfig config = DeskConfig.load();
        final TriliumStore store = DeskConfig.store();
        if (store.pending().isEmpty()) {
            DeskConfig.setStop("");
            return "ok";
        }
        final String token = DeskSecrets.get();
        if (config.server.isEmpty() || token.isEmpty()) {
            DeskConfig.setStop(S.t("trilium_stop_config"));
            // unlike the phone, tried again later: a locked wallet may give the token then
            return "retry";
        }
        try {
            final TriliumClient client = new TriliumClient(config.server, token, TriliumTls.client(config.caPem));
            final int[] sent = {0};
            TriliumRunner.Outcome out;
            do {
                out = TriliumRunner.run(store, config.normalizedServer(), client, (op, result) -> sent[0]++);
            } while (out.sent > 0 && !out.retryLater && out.stoppedBy == null && hasQueued(store, config));
            if (sent[0] > 0) {
                tell(S.t("trilium_saved_n", sent[0]));
            }
            if (out.stoppedBy != null) {
                DeskConfig.setStop(out.message);
                return "stopped";
            }
            if (out.retryLater) {
                DeskConfig.setStop(out.message);
                return "retry";
            }
            DeskConfig.setStop("");
            return "ok";
        } catch (Exception e) {
            DeskConfig.setStop(String.valueOf(e.getMessage()));
            return "retry";
        }
    }

    private static boolean hasQueued(final TriliumStore store, final DeskConfig config) {
        for (JSONObject op : store.pending()) {
            if (TriliumRunner.STATUS_QUEUED.equals(op.optString("status"))
                    && config.normalizedServer().equals(op.optString("server"))) {
                return true;
            }
        }
        return false;
    }

    /** "W kolejce: 3 · Serwer niedostępny", or "" with nothing waiting. */
    public static String status() {
        final List<JSONObject> pending = DeskConfig.store().pending();
        if (pending.isEmpty()) {
            return "";
        }
        final StringBuilder s = new StringBuilder(S.t("trilium_queued_n", pending.size()));
        final String stop = DeskConfig.getStop();
        if (stop.length() > 0) {
            s.append(" · ").append(stop);
        }
        final java.util.Set<String> reasons = new java.util.LinkedHashSet<String>();
        for (JSONObject op : pending) {
            if (!TriliumRunner.STATUS_QUEUED.equals(op.optString("status")) && op.optString("error").length() > 0) {
                reasons.add(op.optString("error"));
            }
        }
        for (String r : reasons) {
            s.append("\n• ").append(r);
        }
        return s.toString();
    }
}
