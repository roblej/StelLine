package com.stelline.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class AdminAuthSecurityTest {

    private static final String TEST_ADMIN_PASSWORD = "test-admin-password-1234";
    private static final String TEST_ADMIN_PASSWORD_HASH =
            new BCryptPasswordEncoder().encode(TEST_ADMIN_PASSWORD);

    @DynamicPropertySource
    static void registerAdminPasswordHash(DynamicPropertyRegistry registry) {
        registry.add("stelline.admin.password-hash", () -> TEST_ADMIN_PASSWORD_HASH);
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unauthenticatedAdminRequestReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/admin/timeline-events"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void unauthenticatedMeReturnsFalse() throws Exception {
        mockMvc.perform(get("/api/v1/admin/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false));
    }

    @Test
    void prometheusEndpointIsPublicAndExposesSessionMetric() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "stelline_naver_session_expired")));
    }

    @Test
    void heartbeatEndpointIsPublic() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/heartbeat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "android-security-test",
                                  "appVersion": "0.1.0",
                                  "listenerConnected": true,
                                  "receivedCount": 0,
                                  "sentSuccessCount": 0,
                                  "sentFailedCount": 0,
                                  "pendingRetryCount": 0
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value("android-security-test"));
    }

    @Test
    void publicTimelineRequestIsAllowedWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/timeline-events"))
                .andExpect(status().isOk());
    }

    @Test
    void loginWithWrongPasswordReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/v1/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void validLoginCreatesAuthenticatedSessionAndLogoutInvalidatesIt() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/v1/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + TEST_ADMIN_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andReturn();

        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertThat(session).isNotNull();

        mockMvc.perform(get("/api/v1/admin/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true));

        mockMvc.perform(get("/api/v1/admin/timeline-events").session(session))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/admin/auth/logout").session(session))
                .andExpect(status().isNoContent());

        assertThat(session.isInvalid()).isTrue();

        mockMvc.perform(get("/api/v1/admin/timeline-events").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validLoginRotatesExistingSessionId() throws Exception {
        MockHttpSession beforeSession = new MockHttpSession();
        String beforeSessionId = beforeSession.getId();

        MvcResult loginResult = mockMvc.perform(post("/api/v1/admin/auth/login")
                        .session(beforeSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + TEST_ADMIN_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andReturn();

        MockHttpSession rotatedSession =
                (MockHttpSession) loginResult.getRequest().getSession(false);
        assertThat(rotatedSession).isNotNull();
        assertThat(rotatedSession.getId()).isNotEqualTo(beforeSessionId);
    }

    @Test
    void invalidAdminTimelinePaginationParamsReturnBadRequest() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/v1/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + TEST_ADMIN_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);

        mockMvc.perform(get("/api/v1/admin/timeline-events")
                        .param("page", "-1")
                        .session(session))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/admin/timeline-events")
                        .param("size", "0")
                        .session(session))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/admin/timeline-events")
                        .param("size", "101")
                        .session(session))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/admin/timeline-events")
                        .param("status", "DRAFT")
                        .param("page", "0")
                        .param("size", "10")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.counts.total").exists());
    }
}
