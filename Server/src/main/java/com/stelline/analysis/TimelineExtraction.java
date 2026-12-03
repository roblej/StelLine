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
            boolean allDay = event.path("allDay").asBoolean();
            Instant start = asInstant(event.path("startsAt").asText(""), allDay);
            String endText = event.path("endsAt").asText("");
            Instant end = endText.isBlank() ? null : asInstant(endText, allDay);
            if (!supportsDate(start, quote)
                    || (end != null && (end.isBefore(start) || !supportsEndDate(start, end, quote)))) {
                return Optional.empty();
            }
            return Optional.of(new Candidate(title, category, start, end, allDay, quote));
        } catch (IllegalArgumentException | DateTimeException ex) {
            return Optional.empty();
        }
    }

    private static Instant asInstant(String value, boolean allDay) {
        if (allDay && value.length() == 10) {
            return LocalDate.parse(value).atStartOfDay(SEOUL).toInstant();
        }
        var instant = OffsetDateTime.parse(value).toInstant();
        return allDay ? instant.atZone(SEOUL).toLocalDate().atStartOfDay(SEOUL).toInstant() : instant;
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
