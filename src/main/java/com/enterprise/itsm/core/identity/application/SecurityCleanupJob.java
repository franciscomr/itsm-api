package com.enterprise.itsm.core.identity.application;

import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SecurityCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(SecurityCleanupJob.class);
    private static final Duration LOGIN_ATTEMPT_RETENTION = Duration.ofHours(24);

    private final AuthJdbcRepository authJdbcRepository;
    private final Clock clock;

    public SecurityCleanupJob(AuthJdbcRepository authJdbcRepository, Clock clock) {
        this.authJdbcRepository = authJdbcRepository;
        this.clock = clock;
    }

    @Scheduled(cron = "${itsm.security.cleanup-cron}")
    @Transactional
    public void cleanUp() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        int deletedTokens = authJdbcRepository.deleteExpiredTokens(now);
        int deletedAttempts = authJdbcRepository.deleteStaleLoginAttempts(now.minus(LOGIN_ATTEMPT_RETENTION));
        log.debug("Security cleanup completed: deletedTokens={}, deletedLoginAttempts={}",
                deletedTokens, deletedAttempts);
    }
}
