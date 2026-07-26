package com.stelline.notification.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.stelline.notification.dto.NaverCafeNotificationRequest;
import com.stelline.notification.exception.NotificationTitleExtractionException;

@Component
public class NaverCafeNotificationTitleExtractor {

    private static final Pattern NEW_ARTICLE_PATTERN = Pattern.compile(
            "^\\s*.+?님의\\s*새글\\s*:\\s*(.+?)\\s*$"
    );

    public String extract(NaverCafeNotificationRequest notification) {
        for (String candidate : candidates(notification)) {
            Matcher matcher = NEW_ARTICLE_PATTERN.matcher(candidate);
            if (matcher.matches() && StringUtils.hasText(matcher.group(1))) {
                return matcher.group(1).strip();
            }
        }
        throw new NotificationTitleExtractionException();
    }

    private List<String> candidates(NaverCafeNotificationRequest notification) {
        List<String> candidates = new ArrayList<>();
        addIfPresent(candidates, notification.bigText());
        addIfPresent(candidates, notification.text());
        if (notification.textLines() != null) {
            notification.textLines().forEach(
                    line -> addIfPresent(candidates, line)
            );
        }
        return candidates;
    }

    private void addIfPresent(List<String> candidates, String value) {
        if (StringUtils.hasText(value)) {
            candidates.add(value);
        }
    }
}
