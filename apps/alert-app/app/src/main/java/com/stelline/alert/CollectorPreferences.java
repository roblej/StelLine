package com.stelline.alert;

import android.content.Context;
import android.content.SharedPreferences;

public final class CollectorPreferences {

    public static final String DEFAULT_SOURCE_PACKAGES = "com.nhn.android.navercafe";
    public static final String DEFAULT_SERVER_BASE_URL = "http://127.0.0.1:8080";

    private static final String PREFERENCES_NAME = "collector_preferences";
    private static final String KEY_SOURCE_PACKAGES = "source_packages";
    private static final String KEY_CAFE_KEYWORD = "cafe_keyword";
    private static final String KEY_AUTHOR_KEYWORD = "author_keyword";
    private static final String KEY_SERVER_BASE_URL = "server_base_url";
    private static final String KEY_API_TOKEN = "collector_api_token";

    private CollectorPreferences() {
    }

    public static Settings load(Context context) {
        SharedPreferences preferences =
                context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);

        return new Settings(
                preferences.getString(KEY_SOURCE_PACKAGES, DEFAULT_SOURCE_PACKAGES),
                preferences.getString(KEY_CAFE_KEYWORD, ""),
                preferences.getString(KEY_AUTHOR_KEYWORD, ""),
                preferences.getString(KEY_SERVER_BASE_URL, DEFAULT_SERVER_BASE_URL),
                preferences.getString(KEY_API_TOKEN, "")
        );
    }

    public static void save(Context context, Settings settings) {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SOURCE_PACKAGES, settings.sourcePackages)
                .putString(KEY_CAFE_KEYWORD, settings.cafeKeyword)
                .putString(KEY_AUTHOR_KEYWORD, settings.authorKeyword)
                .putString(KEY_SERVER_BASE_URL, settings.serverBaseUrl)
                .putString(KEY_API_TOKEN, settings.apiToken)
                .apply();
    }

    public static final class Settings {
        public final String sourcePackages;
        public final String cafeKeyword;
        public final String authorKeyword;
        public final String serverBaseUrl;
        public final String apiToken;

        public Settings(
                String sourcePackages,
                String cafeKeyword,
                String authorKeyword,
                String serverBaseUrl,
                String apiToken
        ) {
            this.sourcePackages = normalize(sourcePackages, DEFAULT_SOURCE_PACKAGES);
            this.cafeKeyword = normalize(cafeKeyword, "");
            this.authorKeyword = normalize(authorKeyword, "");
            this.serverBaseUrl = normalize(serverBaseUrl, DEFAULT_SERVER_BASE_URL);
            this.apiToken = normalize(apiToken, "");
        }

        private static String normalize(String value, String fallback) {
            if (value == null) {
                return fallback;
            }
            String trimmed = value.trim();
            return trimmed.isEmpty() ? fallback : trimmed;
        }
    }
}
