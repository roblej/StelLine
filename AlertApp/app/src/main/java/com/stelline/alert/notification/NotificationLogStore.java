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

public final class NotificationLogStore {

    private static final String TAG = "NotificationLogStore";
    private static final String FILE_NAME = "notification_logs.jsonl";
    private static final int MAX_VISIBLE_LOGS = 100;
    private static final Object FILE_LOCK = new Object();

    private NotificationLogStore() {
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
                Log.e(TAG, "Failed to append notification payload", exception);
            }
        }
    }

    public static List<JSONObject> readRecent(Context context) {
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
                        Log.w(TAG, "Skipped malformed log line", malformedLine);
                    }
                }
            } catch (IOException exception) {
                Log.e(TAG, "Failed to read notification payloads", exception);
                return Collections.emptyList();
            }

            Collections.reverse(result);
            if (result.size() > MAX_VISIBLE_LOGS) {
                return new ArrayList<>(result.subList(0, MAX_VISIBLE_LOGS));
            }
            return result;
        }
    }

    public static void clear(Context context) {
        synchronized (FILE_LOCK) {
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (file.exists() && !file.delete()) {
                Log.w(TAG, "Failed to delete notification log file");
            }
        }
    }
}
