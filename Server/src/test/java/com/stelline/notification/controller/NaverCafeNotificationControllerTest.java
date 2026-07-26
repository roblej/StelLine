package com.stelline.notification.controller;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.naver.service.CafeArticleTitleSearchService;
import com.stelline.notification.service.NaverCafeNotificationTitleExtractor;

@WebMvcTest(NaverCafeNotificationController.class)
@Import(NaverCafeNotificationTitleExtractor.class)
class NaverCafeNotificationControllerTest {

    private static final String ENDPOINT = "/api/v1/notifications/naver-cafe";
    private static final String PAYLOAD_HASH =
            "6f86d081884c7d659a2feaa0c55ad015"
                    + "a3f85e8c0e3038a6cbaa4e0c04a2d9a7";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CafeArticleTitleSearchService searchService;

    @Test
    void triggersExactTitleSearchFromAndroidNotification() throws Exception {
        String title = "새 굿즈 안내";
        var candidate = new CafeArticleCandidate(
                title,
                "https://cafe.naver.com/example-cafe/1",
                "본문",
                "스텔라이브",
                "https://cafe.naver.com/example-cafe",
                true
        );
        given(searchService.searchExactTitle(title))
                .willReturn(new CafeArticleSearchResult(
                        title,
                        title,
                        "https://cafe.naver.com/example-cafe",
                        candidate,
                        List.of(candidate),
                        Instant.parse("2026-07-26T08:00:00Z")
                ));

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(
                                "테스트 카페",
                                "테스트작성자님의 새글: " + title
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payloadHash").value(PAYLOAD_HASH))
                .andExpect(jsonPath("$.searchResult.exactMatch.title").value(title))
                .andExpect(jsonPath("$.searchResult.exactMatch.exactTitleMatch")
                        .value(true));

        verify(searchService).searchExactTitle(title);
    }

    @Test
    void rejectsBlankNotificationCafeTitleWithoutSearching() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(
                                " ",
                                "테스트작성자님의 새글: 제목"
                        )))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(searchService);
    }

    @Test
    void rejectsMalformedPayloadHashWithoutSearching() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(
                                "테스트 카페",
                                "테스트작성자님의 새글: 제목"
                        ).replace(PAYLOAD_HASH, "not-a-hash")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(searchService);
    }

    @Test
    void rejectsNotificationWhenArticleTitleCannotBeExtracted() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload("테스트 카페", "일반 알림")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(
                        "https://stelline.local/problems/"
                                + "notification-title-extraction-failed"
                ));

        verifyNoInteractions(searchService);
    }

    private String validPayload(String cafeTitle, String text) {
        return """
                {
                  "schemaVersion": 1,
                  "sourcePackage": "com.nhn.android.navercafe",
                  "title": "%s",
                  "text": "%s",
                  "bigText": "",
                  "textLines": [],
                  "payloadHash": "%s",
                  "postedAtEpochMillis": 1785052800000,
                  "receivedAtEpochMillis": 1785052801000,
                  "unknownAndroidField": "ignored"
                }
                """.formatted(cafeTitle, text, PAYLOAD_HASH);
    }
}
