package com.stelline.alert.notification;

import com.stelline.alert.CollectorPreferences;

import java.util.Locale;

public final class NotificationFilter {

    private NotificationFilter() {
    }

    public static boolean matches(
            CollectorPreferences.Settings settings,
            String actualPackage,
            String searchableText
    ) {
        if (!matchesPackage(settings.sourcePackages, actualPackage)) {
            return false;
        }

        String normalizedText = normalize(searchableText);
        return containsIfConfigured(normalizedText, settings.cafeKeyword)
                && containsIfConfigured(normalizedText, settings.authorKeyword);
    }

    static boolean matchesPackage(String configuredPackages, String actualPackage) {
        if (actualPackage == null || actualPackage.trim().isEmpty()) {
            return false;
        }

        for (String configured : configuredPackages.split(",")) {
            if (actualPackage.equals(configured.trim())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsIfConfigured(String normalizedText, String keyword) {
        String normalizedKeyword = normalize(keyword);
        return normalizedKeyword.isEmpty() || normalizedText.contains(normalizedKeyword);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
