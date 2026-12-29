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
    private DeviceHeartbeatWorker heartbeatWorker;
    private volatile boolean listenerConnected;

    @Override
    public void onCreate() {
        super.onCreate();
        heartbeatWorker = new DeviceHeartbeatWorker(this);
        heartbeatWorker.start();
        retryWorker = new FailedNotificationRetryWorker(this);
        retryWorker.start();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        listenerConnected = false;
        if (retryWorker != null) {
            retryWorker.stop();
        }
        if (heartbeatWorker != null) {
            heartbeatWorker.setListenerConnected(false);
            heartbeatWorker.triggerFinalAsync();
            heartbeatWorker.stop();
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        listenerConnected = true;
        if (heartbeatWorker != null) {
            heartbeatWorker.setListenerConnected(true);
            heartbeatWorker.triggerAsync();
        }
    }

    @Override
    public void onListenerDisconnected() {
        listenerConnected = false;
        if (heartbeatWorker != null) {
            heartbeatWorker.setListenerConnected(false);
            heartbeatWorker.triggerAsync();
        }
        super.onListenerDisconnected();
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
            boolean groupSummary = payload.optBoolean("isGroupSummary");
            if (!groupSummary) {
                CollectorTelemetryStore.recordReceived(getApplicationContext());
            }
            FILE_EXECUTOR.execute(() -> {
                NotificationWebhookClient.DeliveryResult delivery;
                if (groupSummary) {
                    delivery = NotificationWebhookClient.DeliveryResult.skipped(
                            "묶음 알림 요약은 중복 검색을 막기 위해 전송하지 않습니다."
                    );
                } else {
                    delivery = NotificationWebhookClient.send(
                            settings.serverBaseUrl,
                            payload,
                            settings.apiToken
                    );
                    if ("SUCCEEDED".equals(delivery.status)) {
                        CollectorTelemetryStore.recordSendSuccess(
                                getApplicationContext());
                    } else if ("FAILED".equals(delivery.status)) {
                        CollectorTelemetryStore.recordSendFailure(
                                getApplicationContext());
                    }
                }
                addDeliveryResult(payload, delivery);
                if ("FAILED".equals(delivery.status)) {
                    FailedNotificationRetryWorker.recordFailure(getApplicationContext(), payload);
                }
                NotificationLogStore.append(getApplicationContext(), payload);
                Intent updated = new Intent(ACTION_LOG_UPDATED);
                updated.setPackage(getPackageName());
                sendBroadcast(updated);
                if (heartbeatWorker != null) {
                    heartbeatWorker.setListenerConnected(listenerConnected);
                    heartbeatWorker.triggerAsync();
                }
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
