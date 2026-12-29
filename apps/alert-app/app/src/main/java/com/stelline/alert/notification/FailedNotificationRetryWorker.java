package com.stelline.alert.notification;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.stelline.alert.CollectorPreferences;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class FailedNotificationRetryWorker {

    private static final String TAG = "FailedRetryWorker";
    private static final long RETRY_INTERVAL_MILLIS = 60_000L;
    private static final int MAX_RETRY_ATTEMPTS = 10;
    private static final String ATTEMPTS_KEY = "retryAttempts";

    private final Context context;
    private final Handler handler;
    private final ExecutorService executor;
    private boolean running;

    public FailedNotificationRetryWorker(Context context) {
        this.context = context.getApplicationContext();
        this.handler = new Handler(Looper.getMainLooper());
        this.executor = Executors.newSingleThreadExecutor();
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        handler.postDelayed(this::retryLoop, RETRY_INTERVAL_MILLIS);
        Log.i(TAG, "Retry worker started, interval=" + RETRY_INTERVAL_MILLIS + "ms");
    }

    public void stop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        executor.shutdown();
        Log.i(TAG, "Retry worker stopped");
    }

    private void retryLoop() {
        if (!running) {
            return;
        }
        executor.execute(this::retryPending);
        handler.postDelayed(this::retryLoop, RETRY_INTERVAL_MILLIS);
    }

    private void retryPending() {
        List<JSONObject> pending = FailedNotificationStore.readAll(context);
        if (pending.isEmpty()) {
            return;
        }

        CollectorPreferences.Settings settings = CollectorPreferences.load(context);
        List<JSONObject> remaining = new ArrayList<>();

        for (JSONObject entry : pending) {
            JSONObject payload = entry.optJSONObject("payload");
            if (payload == null) {
                continue;
            }

            int attempts = entry.optInt(ATTEMPTS_KEY, 0);
            if (attempts >= MAX_RETRY_ATTEMPTS) {
                Log.w(TAG, "Dropping notification after " + MAX_RETRY_ATTEMPTS + " attempts: "
                        + payload.optString("payloadHash"));
                continue;
            }

            NotificationWebhookClient.DeliveryResult result =
                    NotificationWebhookClient.send(
                            settings.serverBaseUrl,
                            payload,
                            settings.apiToken
                    );

            if ("SUCCEEDED".equals(result.status)) {
                CollectorTelemetryStore.recordSendSuccess(context);
                Log.i(TAG, "Retry succeeded for " + payload.optString("payloadHash")
                        + " after " + (attempts + 1) + " attempts");
            } else {
                CollectorTelemetryStore.recordSendFailure(context);
                try {
                    entry.put(ATTEMPTS_KEY, attempts + 1);
                    entry.put("lastRetryAtEpochMillis", System.currentTimeMillis());
                    entry.put("lastDeliveryStatus", result.status);
                    entry.put("lastHttpStatus", result.httpStatus);
                    entry.put("lastMessage", result.message);
                } catch (Exception exception) {
                    Log.e(TAG, "Failed to update retry metadata", exception);
                }
                remaining.add(entry);
                Log.w(TAG, "Retry failed (" + result.status + ") for "
                        + payload.optString("payloadHash")
                        + ", attempt " + (attempts + 1) + "/" + MAX_RETRY_ATTEMPTS);
            }
        }

        FailedNotificationStore.rewrite(context, remaining);
    }

    public static void recordFailure(Context context, JSONObject payload) {
        JSONObject entry = new JSONObject();
        try {
            entry.put("payload", payload);
            entry.put("retryAttempts", 0);
            entry.put("failedAtEpochMillis", System.currentTimeMillis());
            FailedNotificationStore.append(context, entry);
            Log.i(TAG, "Recorded failed notification for retry: "
                    + payload.optString("payloadHash"));
        } catch (Exception exception) {
            Log.e(TAG, "Failed to record failed notification", exception);
        }
    }
}