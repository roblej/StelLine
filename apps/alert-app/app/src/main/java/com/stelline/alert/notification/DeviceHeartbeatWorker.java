package com.stelline.alert.notification;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.util.Log;

import com.stelline.alert.CollectorPreferences;

import org.json.JSONObject;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class DeviceHeartbeatWorker {

    private static final String TAG = "DeviceHeartbeatWorker";
    private static final long INITIAL_DELAY_SECONDS = 5L;
    private static final long PERIOD_SECONDS = 300L;
    private static final long TRIGGER_THROTTLE_MILLIS = 5_000L;

    private final Context context;
    private final ScheduledExecutorService executor;
    private final AtomicBoolean listenerConnected = new AtomicBoolean(false);
    private final AtomicBoolean triggerQueued = new AtomicBoolean(false);
    private final AtomicLong lastHeartbeatAttemptAt = new AtomicLong(0L);
    private volatile boolean running;
    private volatile ScheduledFuture<?> periodicTask;

    public DeviceHeartbeatWorker(Context context) {
        this.context = context.getApplicationContext();
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "stelline-device-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        periodicTask = executor.scheduleWithFixedDelay(
                this::sendHeartbeatSafely,
                INITIAL_DELAY_SECONDS,
                PERIOD_SECONDS,
                TimeUnit.SECONDS
        );
        Log.i(TAG, "Heartbeat worker started, period=" + PERIOD_SECONDS + "s");
    }

    public void triggerAsync() {
        if (!running) {
            return;
        }
        long now = System.currentTimeMillis();
        long last = lastHeartbeatAttemptAt.get();
        if (last > 0L && now - last < TRIGGER_THROTTLE_MILLIS) {
            return;
        }
        if (!triggerQueued.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                triggerQueued.set(false);
                sendHeartbeatThrottled();
            });
        } catch (RuntimeException exception) {
            triggerQueued.set(false);
            Log.w(TAG, "Failed to queue heartbeat", exception);
        }
    }

    public void triggerFinalAsync() {
        if (!running) {
            return;
        }
        try {
            executor.execute(this::sendHeartbeatSafely);
        } catch (RuntimeException exception) {
            Log.w(TAG, "Failed to queue final heartbeat", exception);
        }
    }

    public void setListenerConnected(boolean connected) {
        listenerConnected.set(connected);
    }

    public void stop() {
        running = false;
        ScheduledFuture<?> task = periodicTask;
        if (task != null) {
            task.cancel(false);
        }
        executor.shutdown();
        Log.i(TAG, "Heartbeat worker stopped");
    }

    private void sendHeartbeatThrottled() {
        long now = System.currentTimeMillis();
        long last = lastHeartbeatAttemptAt.get();
        if (last > 0L && now - last < TRIGGER_THROTTLE_MILLIS) {
            return;
        }
        sendHeartbeatSafely();
    }

    private void sendHeartbeatSafely() {
        try {
            lastHeartbeatAttemptAt.set(System.currentTimeMillis());
            CollectorPreferences.Settings settings = CollectorPreferences.load(context);
            int pendingRetryCount = FailedNotificationStore.count(context);
            JSONObject snapshot = CollectorTelemetryStore.snapshot(
                    context,
                    listenerConnected.get(),
                    pendingRetryCount,
                    appVersion()
            );
            boolean delivered = DeviceHeartbeatClient.send(
                    settings.serverBaseUrl,
                    snapshot,
                    settings.apiToken
            );
            if (delivered) {
                Log.d(TAG, "Heartbeat delivered for "
                        + snapshot.optString("deviceId"));
            } else {
                Log.w(TAG, "Heartbeat delivery failed for "
                        + snapshot.optString("deviceId"));
            }
        } catch (Exception exception) {
            Log.w(TAG, "Heartbeat sending failed", exception);
        }
    }

    private String appVersion() {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception exception) {
            return "";
        }
    }
}
