package com.stelline.visitor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "stelline.visitor")
public record VisitorLogProperties(
        @DefaultValue("stelline-default-visitor-salt") String hashSalt,
        @DefaultValue("90") int retentionDays,
        @DefaultValue("Asia/Seoul") String timezone
) {
}
