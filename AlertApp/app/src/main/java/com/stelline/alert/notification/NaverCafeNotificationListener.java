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

    private FailedNotificationRetryWorker retryWorker;

    @Override
    public void onCreate() {
        super.onCreate();
        retryWorker = new FailedNotificationRetryWorker(this);
        retryWorker.start();
    }

    @Override
    public void onDestroy() {
        if (retryWorker != null) {
            retryWorker.stop();
        }
        super.onDestroy();
    }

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
                NotificationWebhookClient.DeliveryResult delivery;
                if (payload.optBoolean("isGroupSummary")) {
                    delivery = NotificationWebhookClient.DeliveryResult.skipped(
                            "묶음 알림 요약은 중복 검색을 막기 위해 전송하지 않습니다."
                    );
                } else {
                    delivery = NotificationWebhookClient.send(
                            settings.serverBaseUrl,
                            payload
                    );
                }
                addDeliveryResult(payload, delivery);
                if ("FAILED".equals(delivery.status)) {
                    FailedNotificationRetryWorker.recordFailure(getApplicationContext(), payload);
                }
                NotificationLogStore.append(getApplicationContext(), payload);
                Intent updated = new Intent(ACTION_LOG_UPDATED);
                updated.setPackage(getPackageName());
                sendBroadcast(updated);
            });
        } catch (Exception exception) {
            Log.e(TAG, "Failed to capture notification", exception);
        }
    }

    private void addDeliveryResult(
            JSONObject payload,
            NotificationWebhookClient.DeliveryResult delivery
    ) {
        try {
            payload.put("deliveryStatus", delivery.status);
            if (delivery.httpStatus > 0) {
                payload.put("deliveryHttpStatus", delivery.httpStatus);
            }
            payload.put("deliveryMessage", delivery.message);
            payload.put("deliveryFinishedAtEpochMillis", System.currentTimeMillis());
        } catch (Exception exception) {
            Log.e(TAG, "Failed to attach delivery result", exception);
        }
    }
}
