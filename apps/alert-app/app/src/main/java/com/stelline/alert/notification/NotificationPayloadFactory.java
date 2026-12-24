package com.stelline.alert.notification;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

public final class NotificationPayloadFactory {

    private static final int PAYLOAD_SCHEMA_VERSION = 1;

    private NotificationPayloadFactory() {
    }

    public static JSONObject create(StatusBarNotification statusBarNotification)
            throws JSONException {
        Notification notification = statusBarNotification.getNotification();
        Bundle extras = notification.extras;

        String title = readText(extras, Notification.EXTRA_TITLE);
        String text = readText(extras, Notification.EXTRA_TEXT);
        String bigText = readText(extras, Notification.EXTRA_BIG_TEXT);
        String subText = readText(extras, Notification.EXTRA_SUB_TEXT);
        String infoText = readText(extras, Notification.EXTRA_INFO_TEXT);
        List<String> textLines = readTextLines(extras);
        long postedAtEpochMillis = statusBarNotification.getPostTime();

        JSONObject payload = new JSONObject();
        payload.put("schemaVersion", PAYLOAD_SCHEMA_VERSION);
        payload.put("sourcePackage", statusBarNotification.getPackageName());
        payload.put("notificationKey", statusBarNotification.getKey());
        putNullable(payload, "tag", statusBarNotification.getTag());
        payload.put("notificationId", statusBarNotification.getId());
        payload.put("postedAtEpochMillis", postedAtEpochMillis);
        payload.put("receivedAtEpochMillis", System.currentTimeMillis());
        putNullable(payload, "channelId", notification.getChannelId());
        putNullable(payload, "category", notification.category);
        putNullable(payload, "groupKey", statusBarNotification.getGroupKey());
        payload.put("isGroupSummary",
                (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0);
        payload.put("hasContentIntent", notification.contentIntent != null);
        payload.put("title", title);
        payload.put("text", text);
        payload.put("bigText", bigText);
        payload.put("subText", subText);
        payload.put("infoText", infoText);
        payload.put("textLines", new JSONArray(textLines));
        payload.put("payloadHash", computePayloadHash(
                statusBarNotification.getPackageName(),
                postedAtEpochMillis,
                title,
                text,
                bigText,
                textLines
        ));
        return payload;
    }

    static String computePayloadHash(
            String packageName,
            long postedAtEpochMillis,
            String title,
            String text,
            String bigText,
            List<String> textLines
    ) {
        return sha256(String.join("\n",
                packageName,
                String.valueOf(postedAtEpochMillis),
                title,
                text,
                bigText,
                String.join("\n", textLines)
        ));
    }

    public static String searchableText(StatusBarNotification statusBarNotification) {
        Bundle extras = statusBarNotification.getNotification().extras;
        List<String> values = new ArrayList<>();
        values.add(readText(extras, Notification.EXTRA_TITLE));
        values.add(readText(extras, Notification.EXTRA_TEXT));
        values.add(readText(extras, Notification.EXTRA_BIG_TEXT));
        values.add(readText(extras, Notification.EXTRA_SUB_TEXT));
        values.add(readText(extras, Notification.EXTRA_INFO_TEXT));
        values.addAll(readTextLines(extras));
        return String.join("\n", values);
    }

    private static String readText(Bundle extras, String key) {
        if (extras == null) {
            return "";
        }
        CharSequence value = extras.getCharSequence(key);
        return value == null ? "" : value.toString();
    }

    private static List<String> readTextLines(Bundle extras) {
        List<String> result = new ArrayList<>();
        if (extras == null) {
            return result;
        }

        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines == null) {
            return result;
        }

        for (CharSequence line : lines) {
            if (line != null) {
                result.add(line.toString());
            }
        }
        return result;
    }

    private static void putNullable(JSONObject object, String key, String value)
            throws JSONException {
        object.put(key, value == null ? JSONObject.NULL : value);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte current : bytes) {
                result.append(String.format("%02x", current));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
