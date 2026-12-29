package com.stelline.alert;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.stelline.alert.notification.NaverCafeNotificationListener;
import com.stelline.alert.notification.NotificationLogStore;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {

    private TextView accessStatus;
    private EditText sourcePackagesInput;
    private EditText cafeKeywordInput;
    private EditText authorKeywordInput;
    private EditText serverBaseUrlInput;
    private EditText collectorApiTokenInput;
    private TextView emptyLogs;
    private LinearLayout logContainer;
    private boolean receiverRegistered;

    private final BroadcastReceiver logUpdatedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            renderLogs();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        loadSettings();
        bindActions();
        renderPermissionStatus();
        renderLogs();
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerLogReceiver();
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderPermissionStatus();
        renderLogs();
    }

    @Override
    protected void onStop() {
        if (receiverRegistered) {
            unregisterReceiver(logUpdatedReceiver);
            receiverRegistered = false;
        }
        super.onStop();
    }

    private void bindViews() {
        accessStatus = findViewById(R.id.access_status);
        sourcePackagesInput = findViewById(R.id.source_packages_input);
        cafeKeywordInput = findViewById(R.id.cafe_keyword_input);
        authorKeywordInput = findViewById(R.id.author_keyword_input);
        serverBaseUrlInput = findViewById(R.id.server_base_url_input);
        collectorApiTokenInput = findViewById(R.id.collector_api_token_input);
        emptyLogs = findViewById(R.id.empty_logs);
        logContainer = findViewById(R.id.log_container);
    }

    private void bindActions() {
        findViewById(R.id.open_notification_settings).setOnClickListener(view -> {
            Intent settingsIntent =
                    new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            startActivity(settingsIntent);
        });

        findViewById(R.id.save_filter).setOnClickListener(view -> saveSettings());
        findViewById(R.id.refresh_logs).setOnClickListener(view -> renderLogs());
        findViewById(R.id.clear_logs).setOnClickListener(view -> confirmClearLogs());
    }

    private void loadSettings() {
        CollectorPreferences.Settings settings = CollectorPreferences.load(this);
        sourcePackagesInput.setText(settings.sourcePackages);
        cafeKeywordInput.setText(settings.cafeKeyword);
        authorKeywordInput.setText(settings.authorKeyword);
        serverBaseUrlInput.setText(settings.serverBaseUrl);
        collectorApiTokenInput.setText(settings.apiToken);
    }

    private void saveSettings() {
        String sourcePackages = sourcePackagesInput.getText().toString().trim();
        if (sourcePackages.isEmpty()) {
            sourcePackages = CollectorPreferences.DEFAULT_SOURCE_PACKAGES;
            sourcePackagesInput.setText(sourcePackages);
        }

        CollectorPreferences.Settings settings = new CollectorPreferences.Settings(
                sourcePackages,
                cafeKeywordInput.getText().toString(),
                authorKeywordInput.getText().toString(),
                serverBaseUrlInput.getText().toString(),
                collectorApiTokenInput.getText().toString()
        );
        CollectorPreferences.save(this, settings);
        Toast.makeText(this, R.string.filter_saved, Toast.LENGTH_SHORT).show();
    }

    private void renderPermissionStatus() {
        boolean granted = isNotificationAccessGranted();
        accessStatus.setText(granted
                ? R.string.notification_access_granted
                : R.string.notification_access_denied);
        accessStatus.setTextColor(Color.parseColor(granted ? "#177245" : "#B3261E"));
        accessStatus.setBackgroundResource(granted
                ? R.drawable.status_granted_background
                : R.drawable.status_denied_background);
    }

    private boolean isNotificationAccessGranted() {
        ComponentName componentName =
                new ComponentName(this, NaverCafeNotificationListener.class);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            return manager != null
                    && manager.isNotificationListenerAccessGranted(componentName);
        }

        String enabledListeners = Settings.Secure.getString(
                getContentResolver(),
                "enabled_notification_listeners"
        );
        return enabledListeners != null
                && enabledListeners.contains(componentName.flattenToString());
    }

    private void renderLogs() {
        List<JSONObject> logs = NotificationLogStore.readRecent(this);
        logContainer.removeAllViews();
        emptyLogs.setVisibility(logs.isEmpty() ? View.VISIBLE : View.GONE);

        for (JSONObject payload : logs) {
            TextView card = new TextView(this);
            card.setText(buildSummary(payload));
            card.setTextColor(Color.parseColor("#231F2E"));
            card.setTextSize(14);
            card.setLineSpacing(0, 1.15f);
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            card.setBackgroundResource(R.drawable.log_card_background);
            card.setOnClickListener(view -> showPayload(payload));

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.bottomMargin = dp(10);
            logContainer.addView(card, params);
        }
    }

    private String buildSummary(JSONObject payload) {
        long receivedAt = payload.optLong("receivedAtEpochMillis");
        String formattedTime = new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss",
                Locale.KOREA
        ).format(new Date(receivedAt));

        String title = payload.optString("title");
        String text = payload.optString("text");
        String deliveryStatus = payload.optString("deliveryStatus", "UNKNOWN");
        if (TextUtils.isEmpty(title)) {
            title = getString(R.string.no_title);
        }

        return formattedTime
                + "\n"
                + title
                + (TextUtils.isEmpty(text) ? "" : "\n" + text)
                + "\n"
                + payload.optString("sourcePackage")
                + "\n전송: "
                + deliveryStatus;
    }

    private void showPayload(JSONObject payload) {
        String formattedPayload;
        try {
            formattedPayload = payload.toString(2);
        } catch (JSONException exception) {
            formattedPayload = payload.toString();
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.payload_dialog_title)
                .setMessage(formattedPayload)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void confirmClearLogs() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.clear_logs_title)
                .setMessage(R.string.clear_logs_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.clear, (dialog, which) -> {
                    NotificationLogStore.clear(this);
                    renderLogs();
                })
                .show();
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerLogReceiver() {
        IntentFilter filter =
                new IntentFilter(NaverCafeNotificationListener.ACTION_LOG_UPDATED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(logUpdatedReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(logUpdatedReceiver, filter);
        }
        receiverRegistered = true;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
