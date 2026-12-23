package com.stelline.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.stelline.notification.dto.DeviceHeartbeatRequest;
import com.stelline.notification.dto.DeviceHeartbeatResponse;
import com.stelline.notification.service.DeviceHeartbeatService;

@WebMvcTest(DeviceHeartbeatController.class)
@AutoConfigureMockMvc(addFilters = false)
class DeviceHeartbeatControllerTest {

    private static final String ENDPOINT = "/api/v1/notifications/heartbeat";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeviceHeartbeatService heartbeatService;

    @Test
    void acceptsValidHeartbeat() throws Exception {
        given(heartbeatService.record(any(DeviceHeartbeatRequest.class)))
                .willReturn(new DeviceHeartbeatResponse(
                        "android-0123456789ab",
                        Instant.parse("2026-07-26T08:00:00Z")
                ));

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deviceId": "android-0123456789ab",
                                  "appVersion": "0.1.0",
                                  "listenerConnected": true,
                                  "receivedCount": 10,
                                  "sentSuccessCount": 9,
                                  "sentFailedCount": 1,
                                  "pendingRetryCount": 1,
                                  "lastReceivedAtEpochMillis": 1785052800000,
                                  "lastSentAtEpochMillis": 1785052801000,
                                  "sentAtEpochMillis": 1785052802000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value("android-0123456789ab"))
                .andExpect(jsonPath("$.recordedAt").exists());
    }

    @Test
    void rejectsMissingDeviceId() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"receivedCount": 1}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsNegativeCounters() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"deviceId": "android-1", "receivedCount": -1}
                                """))
                .andExpect(status().isBadRequest());
    }
}
