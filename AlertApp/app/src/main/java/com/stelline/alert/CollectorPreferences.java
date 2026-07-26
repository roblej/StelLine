package com.stelline.alert;

import android.content.Context;
import android.content.SharedPreferences;

public final class CollectorPreferences {

    public static final String DEFAULT_SOURCE_PACKAGES = "com.nhn.android.navercafe";

    private static final String PREFERENCES_NAME = "collector_preferences";
    private static final String KEY_SOURCE_PACKAGES = "source_packages";
    private static final String KEY_CAFE_KEYWORD = "cafe_keyword";
    private static final String KEY_AUTHOR_KEYWORD = "author_keyword";

    private CollectorPreferences() {
    }

    public static Settings load(Context context) {
        SharedPreferences preferences =
                context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);

        return new Settings(
                preferences.getString(KEY_SOURCE_PACKAGES, DEFAULT_SOURCE_PACKAGES),
                preferences.getString(KEY_CAFE_KEYWORD, ""),
                preferences.getString(KEY_AUTHOR_KEYWORD, "")
        );
    }

    public static void save(Context context, Settings settings) {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SOURCE_PACKAGES, settings.sourcePackages)
                .putString(KEY_CAFE_KEYWORD, settings.cafeKeyword)
                .putString(KEY_AUTHOR_KEYWORD, settings.authorKeyword)
                .apply();
    }

    public static final class Settings {
        public final String sourcePackages;
        public final String cafeKeyword;
        public final String authorKeyword;

        public Settings(String sourcePackages, String cafeKeyword, String authorKeyword) {
            this.sourcePackages = normalize(sourcePackages, DEFAULT_SOURCE_PACKAGES);
            this.cafeKeyword = normalize(cafeKeyword, "");
            this.authorKeyword = normalize(authorKeyword, "");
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
