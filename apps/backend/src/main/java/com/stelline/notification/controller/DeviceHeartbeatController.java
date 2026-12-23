package com.stelline.notification.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stelline.notification.dto.DeviceHeartbeatRequest;
import com.stelline.notification.dto.DeviceHeartbeatResponse;
import com.stelline.notification.service.DeviceHeartbeatService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/notifications/heartbeat")
public class DeviceHeartbeatController {

    private final DeviceHeartbeatService heartbeatService;

    public DeviceHeartbeatController(DeviceHeartbeatService heartbeatService) {
        this.heartbeatService = heartbeatService;
    }

    @PostMapping
    public DeviceHeartbeatResponse receive(
            @Valid @RequestBody DeviceHeartbeatRequest request
    ) {
        return heartbeatService.record(request);
    }
}
