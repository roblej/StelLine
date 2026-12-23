package com.stelline.alert.notification;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.UUID;

public final class CollectorTelemetryStore {

    private static final String PREFERENCES_NAME = "stelline_collector_telemetry";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_RECEIVED_COUNT = "received_count";
    private static final String KEY_SENT_SUCCESS_COUNT = "sent_success_count";
    private static final String KEY_SENT_FAILED_COUNT = "sent_failed_count";
    private static final String KEY_LAST_RECEIVED_AT = "last_received_at_epoch_millis";
    private static final String KEY_LAST_SENT_AT = "last_sent_at_epoch_millis";

    private CollectorTelemetryStore() {
    }

    public static synchronized void recordReceived(Context context) {
        SharedPreferences preferences = preferences(context);
        long count = preferences.getLong(KEY_RECEIVED_COUNT, 0L) + 1L;
        preferences.edit()
                .putLong(KEY_RECEIVED_COUNT, count)
                .putLong(KEY_LAST_RECEIVED_AT, System.currentTimeMillis())
                .apply();
    }

    public static synchronized void recordSendSuccess(Context context) {
        SharedPreferences preferences = preferences(context);
        long count = preferences.getLong(KEY_SENT_SUCCESS_COUNT, 0L) + 1L;
        preferences.edit()
                .putLong(KEY_SENT_SUCCESS_COUNT, count)
                .putLong(KEY_LAST_SENT_AT, System.currentTimeMillis())
                .apply();
    }

    public static synchronized void recordSendFailure(Context context) {
        SharedPreferences preferences = preferences(context);
        long count = preferences.getLong(KEY_SENT_FAILED_COUNT, 0L) + 1L;
        preferences.edit()
                .putLong(KEY_SENT_FAILED_COUNT, count)
                .apply();
    }

    public static synchronized JSONObject snapshot(
            Context context,
            boolean listenerConnected,
            int pendingRetryCount,
            String appVersion
    ) {
        SharedPreferences preferences = preferences(context);
        JSONObject payload = new JSONObject();
        try {
            payload.put("deviceId", deviceId(preferences));
            payload.put("appVersion", appVersion == null ? "" : appVersion);
            payload.put("listenerConnected", listenerConnected);
            payload.put("receivedCount", preferences.getLong(KEY_RECEIVED_COUNT, 0L));
            payload.put("sentSuccessCount", preferences.getLong(KEY_SENT_SUCCESS_COUNT, 0L));
            payload.put("sentFailedCount", preferences.getLong(KEY_SENT_FAILED_COUNT, 0L));
            payload.put("pendingRetryCount", Math.max(0, pendingRetryCount));
            long lastReceivedAt = preferences.getLong(KEY_LAST_RECEIVED_AT, 0L);
            if (lastReceivedAt > 0L) {
                payload.put("lastReceivedAtEpochMillis", lastReceivedAt);
            }
            long lastSentAt = preferences.getLong(KEY_LAST_SENT_AT, 0L);
            if (lastSentAt > 0L) {
                payload.put("lastSentAtEpochMillis", lastSentAt);
            }
            payload.put("sentAtEpochMillis", System.currentTimeMillis());
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to build telemetry snapshot", exception);
        }
        return payload;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    private static String deviceId(SharedPreferences preferences) {
        String existing = preferences.getString(KEY_DEVICE_ID, null);
        if (existing != null && !existing.trim().isEmpty()) {
            return existing;
        }
        String generated = "android-" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 12);
        preferences.edit().putString(KEY_DEVICE_ID, generated).apply();
        return generated;
    }
}
