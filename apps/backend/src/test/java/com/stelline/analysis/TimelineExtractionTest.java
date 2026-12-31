package com.stelline.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class TimelineExtractionTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void normalizesTruncatedOffsetMinute() {
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"연말 공연",
                  "category":"OTHER",
                  "startsAt":"2026-12-30T18:00:00+09:0",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """, "12월 30일 오후 6시 연말 공연");

        assertThat(candidates).hasSize(1);
        assertThat(candidates.getFirst().start()).isEqualTo(Instant.parse("2026-12-30T09:00:00Z"));
    }

    @Test
    void normalizesSingleDigitHourAndCompactOffsets() {
        for (String offset : List.of("+9:00", "+9:0", "+0900")) {
            var candidates = validate(event("2026-12-30T18:00:00" + offset));
            assertThat(candidates)
                    .as("offset %s", offset)
                    .hasSize(1);
            assertThat(candidates.getFirst().start()).isEqualTo(Instant.parse("2026-12-30T09:00:00Z"));
        }

        var negative = validate(event("2026-12-30T18:00:00-9:30"));
        assertThat(negative).hasSize(1);
        assertThat(negative.getFirst().start()).isEqualTo(Instant.parse("2026-12-30T09:00:00Z"));
    }

    @Test
    void rejectsAmbiguousOrInvalidOffsets() {
        assertThat(validate(event("2026-12-30T18:00:00+09:3"))).isEmpty();
        assertThat(validate(event("2026-12-30T18:00:00+25:00"))).isEmpty();
    }

    @Test
    void keepsBareDateAsAllDay() {
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"연말 행사",
                  "category":"OFFLINE_EVENT",
                  "startsAt":"2026-12-30",
                  "endsAt":"",
                  "allDay":true,
                  "evidence":"12월 30일 연말 행사"
                }]}
                """, "12월 30일 연말 행사");

        assertThat(candidates).hasSize(1);
        assertThat(candidates.getFirst().allDay()).isTrue();
        assertThat(candidates.getFirst().start()).isEqualTo(Instant.parse("2026-12-29T15:00:00Z"));
    }

    @Test
    void extractsAndNormalizesDescription() {
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"연말 공연",
                  "description":"  스텔라이브 채널에서\\n연말 공연을\\t생중계합니다.  ",
                  "category":"BROADCAST",
                  "startsAt":"2026-12-30T18:00:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """);

        assertThat(candidates).hasSize(1);
        assertThat(candidates.getFirst().description())
                .isEqualTo("스텔라이브 채널에서 연말 공연을 생중계합니다.");
        assertThat(candidates.getFirst().evidence()).isEqualTo("12월 30일 오후 6시");
    }

    @Test
    void fallsBackToEvidenceWhenDescriptionIsMissingOrBlank() {
        var missing = validate("""
                {"events":[{
                  "displayTitle":"연말 공연",
                  "category":"OTHER",
                  "startsAt":"2026-12-30T18:00:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """);
        var blank = validate("""
                {"events":[{
                  "displayTitle":"연말 공연",
                  "description":"   ",
                  "category":"OTHER",
                  "startsAt":"2026-12-30T18:00:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """);

        assertThat(missing).singleElement()
                .satisfies(candidate -> assertThat(candidate.description()).isEqualTo("12월 30일 오후 6시"));
        assertThat(blank).singleElement()
                .satisfies(candidate -> assertThat(candidate.description()).isEqualTo("12월 30일 오후 6시"));
    }

    @Test
    void truncatesOverlyLongDescriptionWithoutDroppingCandidate() {
        String longDescription = "가".repeat(600);
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"연말 공연",
                  "description":"%s",
                  "category":"OTHER",
                  "startsAt":"2026-12-30T18:00:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """.formatted(longDescription));

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.description()).hasSize(500);
            assertThat(candidate.description()).isEqualTo("가".repeat(500));
        });
    }

    @Test
    void matchesEvidenceAcrossInvisibleCharactersNormalizationAndLineBreaks() {
        String evidence = "12월 30일 오후 6시\n사키하네 후야 치지직 채널 : https://chzzk.naver.com/abc";
        String source = "공지\n12월\u200B 30일\uFEFF 오후 6시\u2060\n"
                + Normalizer.normalize("사키하네 후야 치지직 채널", Normalizer.Form.NFD)
                + " : https://chzzk.naver.com/abc\n본문";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"후야 방송",
                  "category":"BROADCAST",
                  "startsAt":"2026-12-30T18:00:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence.replace("\n", "\\n")), source);

        assertThat(candidates)
                .as("source=%s", source)
                .singleElement()
                .satisfies(candidate -> {
                    assertThat(candidate.start()).isEqualTo(Instant.parse("2026-12-30T09:00:00Z"));
                    assertThat(candidate.evidence()).isEqualTo(evidence);
                });
    }

    @Test
    void acceptsVerbatimLineFromMultiLineEvidenceWithTypoInUrlSuffix() {
        String source = "12월 30일 오후 6시\n\n사키하네 후야 치지직 채널 : \n\n"
                + "https://chzzk.naver.com/36ddb9bb4f17593b60f1b63cec86611d";
        String evidence = "12월 30일 오후 6시\n사키하네 후야 치지직 채널 : "
                + "https://chzzk.naver.com/36ddb9bb4f7593b60f1b63cec86611d";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"후야 방송",
                  "description":"사키하네 후야가 12월 30일 오후 6시에 방송합니다.",
                  "category":"BROADCAST",
                  "startsAt":"2026-12-30T18:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence.replace("\n", "\\n")), source);

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.evidence()).isEqualTo("12월 30일 오후 6시");
            assertThat(candidate.description()).isEqualTo("사키하네 후야가 12월 30일 오후 6시에 방송합니다.");
            assertThat(candidate.start()).isEqualTo(Instant.parse("2026-12-30T09:00:00Z"));
        });
    }

    @Test
    void rejectsMultiLineEvidenceWhenDateLineIsNotVerbatim() {
        String source = "12월 30일 오후 6시\n사키하네 후야 치지직 채널 : https://chzzk.naver.com/abc";
        String evidence = "12월 31일 오후 6시\n사키하네 후야 치지직 채널 : https://chzzk.naver.com/abc";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"후야 방송",
                  "category":"BROADCAST",
                  "startsAt":"2026-12-31T18:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence.replace("\n", "\\n")), source);

        assertThat(candidates).isEmpty();
    }

    @Test
    void recoversPeriodClocksAndRollsOmittedYearForward() {
        String evidence = "1월 4일(월) 오후 8시 - 1월 8일(금) 오후 11시 59분";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"새해 팝업 스토어 예약",
                  "category":"APPLICATION",
                  "startsAt":"2026-01-04T18:00+09:00",
                  "endsAt":"2026-01-08T23:59+09:00",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-12-31T07:35:00Z"));

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.start()).isEqualTo(Instant.parse("2027-01-04T11:00:00Z"));
            assertThat(candidate.end()).isEqualTo(Instant.parse("2027-01-08T14:59:00Z"));
        });
    }

    @Test
    void recoversSameClockForBothPeriodEnds() {
        String evidence = "1월 4일 오후 8시 - 1월 8일 오후 8시";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"예약 기간",
                  "category":"APPLICATION",
                  "startsAt":"2026-01-04T18:00+09:00",
                  "endsAt":"2026-01-08T18:00+09:00",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-04-01T09:00:00Z"));

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.start()).isEqualTo(Instant.parse("2026-01-04T11:00:00Z"));
            assertThat(candidate.end()).isEqualTo(Instant.parse("2026-01-08T11:00:00Z"));
        });
    }

    @Test
    void rollsCrossYearPeriodEndForward() {
        String evidence = "12월 28일 오후 6시 ~ 1월 3일 오후 11시 59분";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"연말 이벤트",
                  "category":"OFFLINE_EVENT",
                  "startsAt":"2026-12-28T18:00+09:00",
                  "endsAt":"2026-01-03T23:59+09:00",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-12-20T09:00:00Z"));

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.start()).isEqualTo(Instant.parse("2026-12-28T09:00:00Z"));
            assertThat(candidate.end()).isEqualTo(Instant.parse("2027-01-03T14:59:00Z"));
        });
    }

    @Test
    void keepsExplicitPastYearInEvidence() {
        String evidence = "2026년 1월 4일 오후 8시";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"새해 이벤트",
                  "category":"OTHER",
                  "startsAt":"2026-01-04T20:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-12-31T07:35:00Z"));

        assertThat(candidates).singleElement().satisfies(candidate ->
                assertThat(candidate.start()).isEqualTo(Instant.parse("2026-01-04T11:00:00Z")));
    }

    @Test
    void keepsRecentSameYearDateWithoutRollingForward() {
        String evidence = "12월 25일 오후 6시";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"연말 이벤트",
                  "category":"OFFLINE_EVENT",
                  "startsAt":"2026-12-25T18:00+09:00",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-12-31T07:35:00Z"));

        assertThat(candidates).singleElement().satisfies(candidate ->
                assertThat(candidate.start()).isEqualTo(Instant.parse("2026-12-25T09:00:00Z")));
    }

    @Test
    void rejectsHallucinatedEndClockWhenEvidenceHasOnlyOneClock() {
        String evidence = "1월 4일 오후 8시 - 1월 8일";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"예약 기간",
                  "category":"APPLICATION",
                  "startsAt":"2026-01-04T20:00+09:00",
                  "endsAt":"2026-01-08T23:59+09:00",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-04-01T09:00:00Z"));

        assertThat(candidates).isEmpty();
    }

    @Test
    void keepsExplicitStartYearAndOmittedEndYearInSameYear() {
        String evidence = "2026년 1월 4일 오후 8시 ~ 1월 8일 오후 11시 59분";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"새해 이벤트",
                  "category":"APPLICATION",
                  "startsAt":"2026-01-04T20:00+09:00",
                  "endsAt":"2026-01-08T23:59+09:00",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-12-31T07:35:00Z"));

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.start()).isEqualTo(Instant.parse("2026-01-04T11:00:00Z"));
            assertThat(candidate.end()).isEqualTo(Instant.parse("2026-01-08T14:59:00Z"));
        });
    }

    @Test
    void rejectsSameDayReversedTimeWithoutRollingYear() {
        String evidence = "5월 10일 오후 8시 ~ 오후 6시";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"잘못된 시간",
                  "category":"OTHER",
                  "startsAt":"2026-05-10T20:00+09:00",
                  "endsAt":"2026-05-10T18:00+09:00",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-05-01T09:00:00Z"));

        assertThat(candidates).isEmpty();
    }

    @Test
    void rejectsTwoNonRangeClocksFromRecoveringHallucinatedTimes() {
        String evidence = "5월 10일 오후 6시 입장, 오후 8시 공연 시작";
        var candidates = validate("""
                {"events":[{
                  "displayTitle":"공연",
                  "category":"OFFLINE_EVENT",
                  "startsAt":"2026-05-10T20:00+09:00",
                  "endsAt":"2026-05-10T22:00+09:00",
                  "allDay":false,
                  "evidence":"%s"
                }]}
                """.formatted(evidence), evidence, Instant.parse("2026-05-01T09:00:00Z"));

        assertThat(candidates).isEmpty();
    }

    private List<TimelineExtraction.Candidate> validate(String output) {
        return validate(output, "12월 30일 오후 6시 연말 공연");
    }

    private List<TimelineExtraction.Candidate> validate(String output, String article) {
        return validate(output, article, null);
    }

    private List<TimelineExtraction.Candidate> validate(String output, String article, Instant publishedAt) {
        try {
            return TimelineExtraction.validate(mapper.readTree(output), article, publishedAt);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private String event(String startsAt) {
        return """
                {"events":[{
                  "displayTitle":"연말 공연",
                  "category":"OTHER",
                  "startsAt":"%s",
                  "endsAt":"",
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """.formatted(startsAt);
    }
}
