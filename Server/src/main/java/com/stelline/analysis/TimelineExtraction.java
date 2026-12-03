package com.stelline.analysis;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import com.stelline.timeline.domain.TimelineCategory;

import tools.jackson.databind.JsonNode;

final class TimelineExtraction {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Pattern CLOCK = Pattern.compile(
            "(?<!\\d)(?:(오전|오후)\\s*)?([01]?\\d|2[0-3])\\s*(?::\\s*([0-5]\\d)(?!\\d)|시(?!간)(?:\\s*([0-5]?\\d)\\s*분)?)");

    private TimelineExtraction() {
    }

    static List<Candidate> validate(JsonNode output, String article) {
        if (output == null || !output.path("events").isArray()) {
            throw new IllegalStateException("LLM result does not contain an events array");
        }
        List<Candidate> candidates = new ArrayList<>();
        for (JsonNode event : output.path("events")) {
            candidate(event, article).ifPresent(candidates::add);
        }
        return candidates.stream().distinct().toList();
    }

    private static Optional<Candidate> candidate(JsonNode event, String source) {
        try {
            String title = event.path("displayTitle").asText("").strip();
            String quote = event.path("evidence").asText("").strip();
            if (title.isEmpty() || title.length() > 200 || quote.isEmpty() || !source.contains(quote)
                    || !event.path("allDay").isBoolean()) {
                return Optional.empty();
            }
            var category = TimelineCategory.valueOf(event.path("category").asText(""));
            boolean allDay = !CLOCK.matcher(quote).find();
            Instant start = asInstant(event.path("startsAt").asText(""), allDay);
            String endText = event.path("endsAt").asText("");
            Instant end = endText.isBlank() ? null : asInstant(endText, allDay);
            if (!supportsDate(start, quote) || (!allDay && !supportsClock(start, quote))
                    || (end != null && (end.isBefore(start) || !supportsEndDate(start, end, quote)))) {
                return Optional.empty();
            }
            return Optional.of(new Candidate(title, category, start, end, allDay, quote));
        } catch (IllegalArgumentException | DateTimeException ex) {
            return Optional.empty();
        }
    }

    private static Instant asInstant(String value, boolean allDay) {
        if (allDay) {
            LocalDate date = value.length() == 10 ? LocalDate.parse(value)
                    : OffsetDateTime.parse(value).toLocalDate();
            return date.atStartOfDay(SEOUL).toInstant();
        }
        return OffsetDateTime.parse(value).toInstant();
    }

    private static boolean supportsClock(Instant instant, String quote) {
        var localTime = instant.atZone(SEOUL).toLocalTime();
        var matches = CLOCK.matcher(quote);
        while (matches.find()) {
            int hour = Integer.parseInt(matches.group(2));
            if (matches.group(1) != null) {
                hour = hour % 12 + ("오후".equals(matches.group(1)) ? 12 : 0);
            }
            String minutes = matches.group(3) != null ? matches.group(3) : matches.group(4);
            if (hour == localTime.getHour() && (minutes == null ? 0 : Integer.parseInt(minutes)) == localTime.getMinute()) {
                return true;
            }
        }
        return false;
    }

    private static boolean supportsEndDate(Instant start, Instant end, String quote) {
        if (supportsDate(end, quote)) {
            return true;
        }
        LocalDate first = start.atZone(SEOUL).toLocalDate();
        LocalDate last = end.atZone(SEOUL).toLocalDate();
        if (first.getYear() != last.getYear() || first.getMonth() != last.getMonth()) {
            return false;
        }
        String compressedRange = "(?<!\\d)0?" + first.getMonthValue() + "\\s*월\\s*0?"
                + first.getDayOfMonth() + "\\s*(?:일\\s*)?(?:부터|[~–-])\\s*0?"
                + last.getDayOfMonth() + "\\s*일";
        return Pattern.compile(compressedRange).matcher(quote).find();
    }

    private static boolean supportsDate(Instant instant, String quote) {
        var date = instant.atZone(SEOUL).toLocalDate();
        String month = "0?" + date.getMonthValue();
        String day = "0?" + date.getDayOfMonth();
        String pattern = "(?<!\\d)(?:(\\d{4})\\s*(?:년|[./-])\\s*)?"
                + month + "\\s*(?:월|[./-])\\s*" + day + "(?!\\d)";
        var matches = Pattern.compile(pattern).matcher(quote);
        while (matches.find()) {
            if (matches.group(1) == null || Integer.parseInt(matches.group(1)) == date.getYear()) {
                return true;
            }
        }
        return false;
    }

    record Candidate(String title, TimelineCategory category, Instant start, Instant end,
                     boolean allDay, String evidence) {
    }
}
