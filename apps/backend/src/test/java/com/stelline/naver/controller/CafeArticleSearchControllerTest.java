package com.stelline.naver.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.naver.service.CafeArticleTitleSearchService;

@WebMvcTest(CafeArticleSearchController.class)
@AutoConfigureMockMvc(addFilters = false)
class CafeArticleSearchControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CafeArticleTitleSearchService searchService;

    @Test
    void returnsExactMatchResult() throws Exception {
        String title = "새 굿즈 안내";
        var candidate = new CafeArticleCandidate(
                title,
                "https://cafe.naver.com/tteokbokk1/1",
                "본문",
                "스텔라이브",
                "https://cafe.naver.com/tteokbokk1",
                true
        );
        given(searchService.searchExactTitle(title))
                .willReturn(new CafeArticleSearchResult(
                        title,
                        title,
                        "https://cafe.naver.com/tteokbokk1",
                        candidate,
                        List.of(candidate),
                        Instant.parse("2026-07-26T08:00:00Z")
                ));

        mockMvc.perform(get("/api/v1/naver/cafe-articles/exact-match")
                        .queryParam("title", title))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exactMatch.title").value(title))
                .andExpect(jsonPath("$.exactMatch.exactTitleMatch").value(true));
    }

    @Test
    void rejectsBlankTitle() throws Exception {
        mockMvc.perform(get("/api/v1/naver/cafe-articles/exact-match")
                        .queryParam("title", " "))
                .andExpect(status().isBadRequest());
    }
}
