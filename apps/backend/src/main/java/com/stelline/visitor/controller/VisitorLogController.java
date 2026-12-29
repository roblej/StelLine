package com.stelline.visitor.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stelline.visitor.dto.RecordVisitRequest;
import com.stelline.visitor.service.ClientIpResolver;
import com.stelline.visitor.service.VisitorLogService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/visits")
public class VisitorLogController {

    private final VisitorLogService visitorLogService;
    private final ClientIpResolver clientIpResolver;

    public VisitorLogController(
            VisitorLogService visitorLogService,
            ClientIpResolver clientIpResolver
    ) {
        this.visitorLogService = visitorLogService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping
    public ResponseEntity<Void> recordVisit(
            @Valid @RequestBody(required = false) RecordVisitRequest request,
            HttpServletRequest httpRequest
    ) {
        String path = request == null ? null : request.path();
        String referrer = request == null ? null : request.referrer();
        String userAgent = httpRequest.getHeader("User-Agent");
        String clientIp = clientIpResolver.resolve(httpRequest);

        visitorLogService.recordVisit(path, referrer, userAgent, clientIp);
        return ResponseEntity.noContent().build();
    }
}
