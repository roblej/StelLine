package com.stelline.alert.notification;

import android.content.Intent;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import com.stelline.alert.CollectorPreferences;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class NaverCafeNotificationListener extends NotificationListenerService {

    public static final String ACTION_LOG_UPDATED =
            "com.stelline.alert.action.NOTIFICATION_LOG_UPDATED";

    private static final String TAG = "NaverCafeListener";
    private static final ExecutorService FILE_EXECUTOR =
            Executors.newSingleThreadExecutor();

    @Override
    public void onNotificationPosted(StatusBarNotification statusBarNotification) {
        if (statusBarNotification == null || statusBarNotification.getNotification() == null) {
            return;
        }

        CollectorPreferences.Settings settings = CollectorPreferences.load(this);
        String searchableText =
                NotificationPayloadFactory.searchableText(statusBarNotification);

        if (!NotificationFilter.matches(
                settings,
                statusBarNotification.getPackageName(),
                searchableText
        )) {
            return;
        }

        try {
            JSONObject payload = NotificationPayloadFactory.create(statusBarNotification);
            FILE_EXECUTOR.execute(() -> {
                NotificationLogStore.append(getApplicationContext(), payload);
                Intent updated = new Intent(ACTION_LOG_UPDATED);
                updated.setPackage(getPackageName());
                sendBroadcast(updated);
            });
        } catch (Exception exception) {
            Log.e(TAG, "Failed to capture notification", exception);
        }
    }
}
