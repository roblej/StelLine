package com.stelline.visitor.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.stelline.visitor.service.VisitorLogService;

@SpringBootTest
@AutoConfigureMockMvc
class VisitorLogControllerTest {

    private static final String ENDPOINT = "/api/v1/visits";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)";
    private static final String BODY = """
            {"path":"/","referrer":null}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private VisitorLogService visitorLogService;

    @Test
    void recordsVisitWithoutAuthentication() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY)
                        .header("User-Agent", USER_AGENT)
                        .header("CF-Connecting-IP", "203.0.113.1"))
                .andExpect(status().isNoContent());

        verify(visitorLogService).recordVisit(
                eq("/"),
                isNull(),
                eq(USER_AGENT),
                eq("203.0.113.1")
        );
    }

    @Test
    void resolvesClientIpByHeaderPriority() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY)
                        .header("User-Agent", USER_AGENT)
                        .header("CF-Connecting-IP", "203.0.113.1")
                        .header("X-Real-IP", "198.51.100.2")
                        .header("X-Forwarded-For", "192.0.2.3, 10.0.0.1"))
                .andExpect(status().isNoContent());
        verify(visitorLogService).recordVisit("/", null, USER_AGENT, "203.0.113.1");

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY)
                        .header("User-Agent", USER_AGENT)
                        .header("X-Real-IP", " 198.51.100.2 ")
                        .header("X-Forwarded-For", "192.0.2.3, 10.0.0.1"))
                .andExpect(status().isNoContent());
        verify(visitorLogService).recordVisit("/", null, USER_AGENT, "198.51.100.2");

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY)
                        .header("User-Agent", USER_AGENT)
                        .header("X-Forwarded-For", " 192.0.2.3 , 10.0.0.1"))
                .andExpect(status().isNoContent());
        verify(visitorLogService).recordVisit("/", null, USER_AGENT, "192.0.2.3");
    }

    @Test
    void ignoresRefererHeaderWhenRequestReferrerIsNull() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", "https://search.example.com/")
                        .header("X-Real-IP", "198.51.100.2"))
                .andExpect(status().isNoContent());

        verify(visitorLogService).recordVisit(
                eq("/"),
                isNull(),
                eq(USER_AGENT),
                eq("198.51.100.2")
        );
    }

    @Test
    void rejectsOversizedRequestBody() throws Exception {
        String oversizedPath = "/" + "a".repeat(300);
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"" + oversizedPath + "\"}")
                        .header("User-Agent", USER_AGENT)
                        .header("X-Real-IP", "198.51.100.2"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(visitorLogService);
    }
}
