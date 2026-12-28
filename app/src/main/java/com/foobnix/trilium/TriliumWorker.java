package com.foobnix.trilium;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.R;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Sends the queued quotes in the background.
 *
 * A network being there says nothing about a home server being reachable, so the worker only waits
 * for some network and then simply tries: no answer means trying again later, at growing intervals
 * (WorkManager's exponential back-off). A refused token or certificate stops it until the settings
 * change or Retry is pressed - trying again would only be refused again.
 */
public class TriliumWorker extends Worker {

    private static final String NAME = "trilium-quotes";

    public TriliumWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /** Starts sending now; what is waiting in back-off is tried at once too. */
    public static void start(final Context c) {
        final OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(TriliumWorker.class)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(c.getApplicationContext()).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request);
    }

    /** Retry: blocked entries and a stopped queue are tried again. */
    public static void retry(final Context c) {
        TriliumRunner.resetBlocked(TriliumConfig.store(c));
        TriliumConfig.setStop(c, "");
        start(c);
    }

    @NonNull @Override public Result doWork() {
        final Context c = getApplicationContext();
        // Two runs never send at the same time (a Retry replacing a run still in a request)
        synchronized (TriliumWorker.class) {
            return send(c);
        }
    }

    private Result send(final Context c) {
        final TriliumConfig config = TriliumConfig.load(c);
        final TriliumStore store = TriliumConfig.store(c);
        if (store.pending().isEmpty()) {
            TriliumConfig.setStop(c, "");
            return Result.success();
        }
        final String token = TriliumConfig.getToken(c);
        if (config.server.isEmpty() || token.isEmpty()) {
            TriliumConfig.setStop(c, c.getString(R.string.trilium_stop_config));
            return Result.success();
        }
        try {
            final TriliumClient client = new TriliumClient(config.server, token, TriliumTls.client(config.caPem));
            final int[] sent = {0};
            TriliumRunner.Outcome out;
            do {
                out = TriliumRunner.run(store, config.normalizedServer(), client, (op, result) -> sent[0]++);
            } while (out.sent > 0 && !out.retryLater && out.stoppedBy == null && hasQueued(store, config));
            if (sent[0] > 0) {
                final int n = sent[0];
                new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(c,
                        c.getResources().getQuantityString(R.plurals.trilium_saved_n, n, n), Toast.LENGTH_SHORT).show());
            }
            LOG.d("Trilium sent", sent[0], "retry", out.retryLater, "stopped", out.stoppedBy);
            if (out.stoppedBy != null) {
                TriliumConfig.setStop(c, out.message);
                return Result.success();
            }
            if (out.retryLater) {
                TriliumConfig.setStop(c, out.message);
                return Result.retry();
            }
            TriliumConfig.setStop(c, "");
            return Result.success();
        } catch (Exception e) {
            LOG.e(e);
            TriliumConfig.setStop(c, String.valueOf(e.getMessage()));
            return Result.retry();
        }
    }

    private static boolean hasQueued(final TriliumStore store, final TriliumConfig config) {
        for (JSONObject op : store.pending()) {
            if (TriliumRunner.STATUS_QUEUED.equals(op.optString("status"))
                    && config.normalizedServer().equals(op.optString("server"))) {
                return true;
            }
        }
        return false;
    }

    /** "3 w kolejce · Serwer niedostępny", or "" with nothing waiting. */
    public static String status(final Context c) {
        final List<JSONObject> pending = TriliumConfig.store(c).pending();
        if (pending.isEmpty()) {
            return "";
        }
        final StringBuilder s = new StringBuilder(
                c.getResources().getQuantityString(R.plurals.trilium_queued_n, pending.size(), pending.size()));
        final String stop = TriliumConfig.getStop(c);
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
