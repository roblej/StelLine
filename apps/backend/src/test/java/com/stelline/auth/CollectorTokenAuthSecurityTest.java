package com.stelline.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "stelline.collector.api-token=test-collector-secret")
class CollectorTokenAuthSecurityTest {

    private static final String TEST_TOKEN = "test-collector-secret";
    private static final String HEARTBEAT_ENDPOINT = "/api/v1/notifications/heartbeat";
    private static final String NAVER_CAFE_ENDPOINT = "/api/v1/notifications/naver-cafe";
    private static final String HEARTBEAT_PAYLOAD = """
            {
              "deviceId": "android-collector-auth-test",
              "appVersion": "0.1.0",
              "listenerConnected": true,
              "receivedCount": 0,
              "sentSuccessCount": 0,
              "sentFailedCount": 0,
              "pendingRetryCount": 0
            }
            """;
    private static final String NAVER_CAFE_PAYLOAD = """
            {
              "schemaVersion": 1,
              "sourcePackage": "com.nhn.android.navercafe",
              "title": "수집기 알림",
              "text": "제목 형식이 아닌 최소 본문",
              "payloadHash": "6f86d081884c7d659a2feaa0c55ad015a3f85e8c0e3038a6cbaa4e0c04a2d9a7",
              "postedAtEpochMillis": 1785052800000,
              "receivedAtEpochMillis": 1785052800001
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void heartbeatWithoutAuthorizationReturnsUnauthorized() throws Exception {
        mockMvc.perform(post(HEARTBEAT_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(HEARTBEAT_PAYLOAD))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void heartbeatWithWrongTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(post(HEARTBEAT_ENDPOINT)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(HEARTBEAT_PAYLOAD))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void heartbeatWithValidTokenReturnsOk() throws Exception {
        mockMvc.perform(post(HEARTBEAT_ENDPOINT)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TEST_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(HEARTBEAT_PAYLOAD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value("android-collector-auth-test"));
    }

    @Test
    void naverCafeWithoutAuthorizationReturnsUnauthorized() throws Exception {
        mockMvc.perform(post(NAVER_CAFE_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NAVER_CAFE_PAYLOAD))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void naverCafeWithWrongTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(post(NAVER_CAFE_ENDPOINT)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NAVER_CAFE_PAYLOAD))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void naverCafeWithValidTokenPassesCollectorAuth() throws Exception {
        mockMvc.perform(post(NAVER_CAFE_ENDPOINT)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TEST_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(NAVER_CAFE_PAYLOAD))
                .andExpect(status().isBadRequest());
    }

    @Test
    void publicTimelineRequestIsUnaffected() throws Exception {
        mockMvc.perform(get("/api/v1/timeline-events"))
                .andExpect(status().isOk());
    }
}
