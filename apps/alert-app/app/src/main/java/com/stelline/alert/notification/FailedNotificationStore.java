package com.stelline.alert.notification;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class FailedNotificationStore {

    private static final String TAG = "FailedNotificationStore";
    private static final String FILE_NAME = "failed_notifications.jsonl";
    private static final Object FILE_LOCK = new Object();

    private FailedNotificationStore() {
    }

    public static void append(Context context, JSONObject payload) {
        synchronized (FILE_LOCK) {
            try (FileOutputStream stream =
                         context.openFileOutput(FILE_NAME, Context.MODE_APPEND);
                 OutputStreamWriter writer =
                         new OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
                writer.write(payload.toString());
                writer.write('\n');
            } catch (IOException exception) {
                Log.e(TAG, "Failed to append failed notification", exception);
            }
        }
    }

    public static List<JSONObject> readAll(Context context) {
        synchronized (FILE_LOCK) {
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (!file.exists()) {
                return Collections.emptyList();
            }

            List<JSONObject> result = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) {
                        continue;
                    }
                    try {
                        result.add(new JSONObject(line));
                    } catch (Exception malformedLine) {
                        Log.w(TAG, "Skipped malformed failed-notification line", malformedLine);
                    }
                }
            } catch (IOException exception) {
                Log.e(TAG, "Failed to read failed notifications", exception);
                return Collections.emptyList();
            }
            return result;
        }
    }

    public static int count(Context context) {
        return readAll(context).size();
    }

    public static void removeAll(Context context) {
        synchronized (FILE_LOCK) {
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (file.exists() && !file.delete()) {
                Log.w(TAG, "Failed to delete failed notifications file");
            }
        }
    }

    public static void rewrite(Context context, List<JSONObject> payloads) {
        synchronized (FILE_LOCK) {
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (payloads.isEmpty()) {
                if (file.exists() && !file.delete()) {
                    Log.w(TAG, "Failed to delete empty failed notifications file");
                }
                return;
            }
            try (FileOutputStream stream = new FileOutputStream(file);
                 OutputStreamWriter writer =
                         new OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
                for (JSONObject payload : payloads) {
                    writer.write(payload.toString());
                    writer.write('\n');
                }
            } catch (IOException exception) {
                Log.e(TAG, "Failed to rewrite failed notifications file", exception);
            }
        }
    }
}