package com.enterprise.itsm.shared.config;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "itsm")
public record ItsmProperties(
        ZoneId timeZone,
        Security security
) {
    public record Security(
            Duration tokenTtl,
            Duration loginLockDuration,
            String cleanupCron
    ) {
    }
}
