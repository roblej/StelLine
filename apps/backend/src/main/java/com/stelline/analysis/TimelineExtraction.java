package com.stelline.analysis;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.stelline.timeline.domain.TimelineCategory;

import tools.jackson.databind.JsonNode;

public final class TimelineExtraction {

    private static final Logger log = LoggerFactory.getLogger(TimelineExtraction.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Pattern CLOCK = Pattern.compile(
            "(?<!\\d)(?:(오전|오후|AM|PM)\\s*)?([01]?\\d|2[0-3])\\s*"
            + "(?::\\s*([0-5]\\d)(?!\\d)(?:\\s*(AM|PM)(?![A-Z]))?"
            + "|시(?!간)(?:\\s*([0-5]?\\d)\\s*분)?|(AM|PM)(?![A-Z]))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FULL_DATE = Pattern.compile(
            "(?<!\\d)(\\d{4})\\s*(?:년|[./-])\\s*(\\d{1,2})"
            + "\\s*(?:월|[./-])\\s*(\\d{1,2})(?!\\d)");
    private static final Pattern INVISIBLE = Pattern.compile("\\p{Cf}+");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern RANGE_SEPARATOR = Pattern.compile("[~–—-]|부터");
    private static final Pattern COLON_OFFSET = Pattern.compile("^(.*T.*)([+-])(\\d{1,2}):(\\d{1,2})$");
    private static final Pattern COMPACT_OFFSET = Pattern.compile("^(.*T.*)([+-])(\\d{2})(\\d{2})$");

    private TimelineExtraction() {
    }

    public static List<Candidate> validate(JsonNode output, String article) {
        return validate(output, article, null);
    }

    public static List<Candidate> validate(JsonNode output, String article, Instant publishedAt) {
        if (output == null || !output.path("events").isArray()) {
            throw new IllegalStateException("LLM result does not contain an events array");
        }
        List<Candidate> candidates = new ArrayList<>();
        for (JsonNode event : output.path("events")) {
            candidate(event, article, publishedAt).ifPresent(candidates::add);
        }
        return candidates.stream().distinct().toList();
    }

    private static Optional<Candidate> candidate(JsonNode event, String source, Instant publishedAt) {
        String title = event.path("displayTitle").asText("").strip();
        String startText = event.path("startsAt").asText("").strip();
        String endText = event.path("endsAt").asText("").strip();
        try {
            String quote = event.path("evidence").asText("").strip();
            if (title.isEmpty() || title.length() > 200 || quote.isEmpty() || !event.path("allDay").isBoolean()) {
                log.debug("Rejecting timeline candidate: title='{}', startsAt='{}', endsAt='{}', reason={}",
                        title, startText, endText, "missing or invalid fields or evidence mismatch");
                return Optional.empty();
            }
            var category = TimelineCategory.valueOf(event.path("category").asText(""));
            if (normalize(source).contains(normalize(quote))) {
                return matchCandidate(event, source, quote, title, startText, endText, category, publishedAt);
            }
            if (quote.contains("\n") || quote.contains("\r")) {
                for (String line : quote.split("\\R+")) {
                    String stripped = line.strip();
                    if (stripped.isEmpty()) {
                        continue;
                    }
                    var matched = matchCandidate(event, source, stripped, title, startText, endText, category,
                            publishedAt);
                    if (matched.isPresent()) {
                        return matched;
                    }
                }
                return Optional.empty();
            }
            return matchCandidate(event, source, quote, title, startText, endText, category, publishedAt);
        } catch (IllegalArgumentException | DateTimeException ex) {
            log.debug("Rejecting timeline candidate: title='{}', startsAt='{}', endsAt='{}', reason={}",
                    title, startText, endText,
                    ex.getClass().getSimpleName() + ": " + ex.getMessage());
            return Optional.empty();
        }
    }

    private static Optional<Candidate> matchCandidate(JsonNode event, String source, String quote,
            String title, String startText, String endText, TimelineCategory category, Instant publishedAt) {
        if (!normalize(source).contains(normalize(quote))) {
            log.debug("Rejecting timeline candidate: title='{}', startsAt='{}', endsAt='{}', reason={}",
                    title, startText, endText, "missing or invalid fields or evidence mismatch");
            return Optional.empty();
        }
        String datedEvidence = normalize(quote);
        List<LocalTime> clockList = clocksIn(datedEvidence);
        Set<LocalTime> uniqueClocks = new LinkedHashSet<>(clockList);
        boolean allDay = uniqueClocks.isEmpty();
        List<LocalTime> periodClocks = !endText.isEmpty() && clockList.size() == 2
                && hasRangeSeparatorBetweenFirstTwoClocks(datedEvidence)
                ? clockList : List.of();
        Set<LocalTime> startClocks = periodClocks.isEmpty() ? uniqueClocks : Set.of(periodClocks.getFirst());
        Set<LocalTime> endClocks = periodClocks.isEmpty() ? uniqueClocks : Set.of(periodClocks.getLast());
        boolean recoverStartClock = periodClocks.isEmpty() ? endText.isEmpty() : true;
        boolean recoverEndClock = !periodClocks.isEmpty();
        Instant start = startText.isEmpty()
                ? recoverSingleDate(datedEvidence, endText, uniqueClocks)
                : asInstant(startText, startClocks, recoverStartClock);
        Instant end = endText.isEmpty() ? null : asInstant(endText, endClocks, recoverEndClock);
        if (publishedAt != null) {
            LocalDate publishedDate = publishedAt.atZone(SEOUL).toLocalDate();
            LocalDate startDate = start.atZone(SEOUL).toLocalDate();
            boolean startHasExplicitYear = hasExplicitYear(startDate, datedEvidence);
            boolean startRolledForward = false;
            if (!startHasExplicitYear
                    && startDate.isBefore(publishedDate.minusMonths(6))) {
                start = start.atZone(SEOUL).plusYears(1).toInstant();
                startRolledForward = true;
            }
            if (end != null) {
                LocalDate endDate = end.atZone(SEOUL).toLocalDate();
                if (!hasExplicitYear(endDate, datedEvidence)
                        && (startRolledForward
                            || (endDate.isBefore(startDate)
                                && !endDate.plusYears(1).isAfter(startDate.plusMonths(6))))) {
                    end = end.atZone(SEOUL).plusYears(1).toInstant();
                }
            }
        }
        if (!supportsDate(start, datedEvidence)
                || (end != null && (end.isBefore(start) || !supportsEndDate(start, end, datedEvidence)))) {
            log.debug("Rejecting timeline candidate: title='{}', startsAt='{}', endsAt='{}', reason={}",
                    title, startText, endText, "date/endDate validation failed");
            return Optional.empty();
        }
        String description = normalize(event.path("description").asText("").strip()).strip();
        if (description.isEmpty()) {
            description = quote;
        } else if (description.length() > 500) {
            description = description.substring(0, 500).strip();
        }
        return Optional.of(new Candidate(title, description, category, start, end, allDay, quote));
    }

    private static String normalize(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFC);
        normalized = INVISIBLE.matcher(normalized).replaceAll("");
        return WHITESPACE.matcher(normalized).replaceAll(" ");
    }

    private static Instant recoverSingleDate(String quote, String endText, Set<LocalTime> clocks) {
        var dates = new LinkedHashSet<LocalDate>();
        var matches = FULL_DATE.matcher(quote);
        while (matches.find()) {
            dates.add(LocalDate.of(Integer.parseInt(matches.group(1)),
                    Integer.parseInt(matches.group(2)), Integer.parseInt(matches.group(3))));
        }
        if (dates.size() != 1 || !endText.isEmpty()) {
            throw new IllegalArgumentException("No unambiguous date in the evidence");
        }
        return asInstant(dates.iterator().next().toString(), clocks, true);
    }

    private static Instant asInstant(String value, Set<LocalTime> clocks, boolean recoverClock) {
        String iso = value.replace(' ', 'T');
        LocalDateTime stated;
        LocalDateTime inSeoul;
        if (iso.length() == 10) {
            stated = LocalDate.parse(iso).atStartOfDay();
            inSeoul = stated;
        } else {
            try {
                var offset = OffsetDateTime.parse(normalizeOffset(iso));
                stated = offset.toLocalDateTime();
                inSeoul = offset.atZoneSameInstant(SEOUL).toLocalDateTime();
            } catch (DateTimeParseException ex) {
                stated = LocalDateTime.parse(iso);
                inSeoul = stated;
            }
        }
        if (clocks.isEmpty()) {
            return stated.toLocalDate().atStartOfDay(SEOUL).toInstant();
        }
        if (clocks.contains(inSeoul.toLocalTime())) {
            return inSeoul.atZone(SEOUL).toInstant();
        }
        if (clocks.contains(stated.toLocalTime())) {
            return stated.atZone(SEOUL).toInstant();
        }
        if (recoverClock && clocks.size() == 1) {
            return stated.toLocalDate().atTime(clocks.iterator().next()).atZone(SEOUL).toInstant();
        }
        throw new IllegalArgumentException("No unambiguous time in the evidence");
    }

    private static String normalizeOffset(String iso) {
        if (iso.length() == 10 || !iso.contains("T")) {
            return iso;
        }
        var colon = COLON_OFFSET.matcher(iso);
        if (colon.matches()) {
            String hour = colon.group(3);
            String minute = colon.group(4);
            if (minute.equals("0")) {
                return colon.group(1) + colon.group(2) + String.format("%02d:00", Integer.parseInt(hour));
            }
            if (minute.length() == 2) {
                return colon.group(1) + colon.group(2) + String.format("%02d:%s", Integer.parseInt(hour), minute);
            }
            return iso;
        }
        var compact = COMPACT_OFFSET.matcher(iso);
        if (compact.matches()) {
            return compact.group(1) + compact.group(2) + compact.group(3) + ":" + compact.group(4);
        }
        return iso;
    }

    private static boolean hasRangeSeparatorBetweenFirstTwoClocks(String quote) {
        var matches = CLOCK.matcher(quote);
        if (!matches.find()) {
            return false;
        }
        int firstEnd = matches.end();
        if (!matches.find()) {
            return false;
        }
        int secondStart = matches.start();
        return RANGE_SEPARATOR.matcher(quote.substring(firstEnd, secondStart)).find();
    }

    private static List<LocalTime> clocksIn(String quote) {
        List<LocalTime> clocks = new ArrayList<>();
        var matches = CLOCK.matcher(quote);
        while (matches.find()) {
            int hour = Integer.parseInt(matches.group(2));
            String suffix = matches.group(4) != null ? matches.group(4) : matches.group(6);
            String meridiem = matches.group(1) != null ? matches.group(1) : suffix;
            if (meridiem != null) {
                if (hour < 1 || hour > 12) {
                    continue;
                }
                boolean afternoon = "오후".equals(meridiem) || "PM".equalsIgnoreCase(meridiem);
                hour = hour % 12 + (afternoon ? 12 : 0);
            }
            String minutes = matches.group(3) != null ? matches.group(3) : matches.group(5);
            clocks.add(LocalTime.of(hour, minutes == null ? 0 : Integer.parseInt(minutes)));
        }
        return clocks;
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

    private static boolean hasExplicitYear(LocalDate date, String quote) {
        String month = "0?" + date.getMonthValue();
        String day = "0?" + date.getDayOfMonth();
        String pattern = "(?<!\\d)(?:(\\d{4})\\s*(?:년|[./-])\\s*)?"
                + month + "\\s*(?:월|[./-])\\s*" + day + "(?!\\d)";
        var matches = Pattern.compile(pattern).matcher(quote);
        while (matches.find()) {
            if (matches.group(1) != null) {
                return true;
            }
        }
        return false;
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

    public record Candidate(String title, String description, TimelineCategory category, Instant start, Instant end,
                            boolean allDay, String evidence) {
    }
}
