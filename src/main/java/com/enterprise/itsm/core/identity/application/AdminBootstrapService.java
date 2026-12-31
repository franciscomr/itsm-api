package com.enterprise.itsm.core.identity.application;

import com.enterprise.itsm.core.audit.application.AuditEntry;
import com.enterprise.itsm.core.audit.application.AuditOutcome;
import com.enterprise.itsm.core.audit.application.AuditService;
import com.enterprise.itsm.core.identity.domain.User;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository.UserRow;
import com.enterprise.itsm.core.identity.persistence.UserJpaRepository;
import com.enterprise.itsm.shared.util.SystemActors;
import com.enterprise.itsm.shared.util.UuidV7;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminBootstrapService {

    private static final int MAX_EMAIL_LENGTH = 180;
    private static final int MIN_PASSWORD_BYTES = 12;
    private static final int MAX_PASSWORD_BYTES = 72;

    private final AuthJdbcRepository authJdbcRepository;
    private final UserJpaRepository userJpaRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final Clock clock;

    public AdminBootstrapService(
            AuthJdbcRepository authJdbcRepository,
            UserJpaRepository userJpaRepository,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            Clock clock
    ) {
        this.authJdbcRepository = authJdbcRepository;
        this.userJpaRepository = userJpaRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public void bootstrapIfNeeded(String rawEmail, String rawPassword) {
        if (rawEmail == null || rawEmail.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            return;
        }

        authJdbcRepository.acquireAdvisoryLock(AdvisoryLockKeys.EFFECTIVE_ADMIN);

        if (authJdbcRepository.countEffectiveAdmins() > 0) {
            return;
        }

        String emailNormalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (emailNormalized.isEmpty() || emailNormalized.length() > MAX_EMAIL_LENGTH) {
            throw new IllegalStateException(
                    "ITSM_ADMIN_EMAIL must be non-blank and at most " + MAX_EMAIL_LENGTH + " characters");
        }
        int passwordBytes = rawPassword.getBytes(StandardCharsets.UTF_8).length;
        if (passwordBytes < MIN_PASSWORD_BYTES || passwordBytes > MAX_PASSWORD_BYTES) {
            throw new IllegalStateException(
                    "ITSM_ADMIN_PASSWORD must be between " + MIN_PASSWORD_BYTES
                            + " and " + MAX_PASSWORD_BYTES + " UTF-8 bytes");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Optional<UserRow> existingUser = authJdbcRepository.findActiveUserByEmail(emailNormalized);

        UUID userId;
        boolean createdUser;
        if (existingUser.isPresent()) {
            UserRow user = existingUser.get();
            if (user.employeeId() != null) {
                boolean employeeActive = authJdbcRepository.isEmployeeActive(user.employeeId()).orElse(false);
                if (!employeeActive) {
                    throw new IllegalStateException(
                            "Cannot bootstrap effective ADMIN: existing user '" + emailNormalized
                                    + "' is linked to an inactive employee (" + user.employeeId() + ")");
                }
            }
            userId = user.id();
            createdUser = false;
        } else {
            userId = UuidV7.generate();
            String passwordHash = passwordEncoder.encode(rawPassword);
            User user = User.create(userId, emailNormalized, passwordHash, null, now, SystemActors.SYSTEM);
            userJpaRepository.saveAndFlush(user);
            createdUser = true;
        }

        UUID adminRoleId = authJdbcRepository.findActiveAdminRoleId()
                .orElseThrow(() -> new IllegalStateException("Active ADMIN role not found in database"));
        boolean roleAssigned = authJdbcRepository.assignGlobalAdminRoleIfAbsent(
                userId, adminRoleId, now, SystemActors.SYSTEM);

        if (createdUser || roleAssigned) {
            auditService.record(new AuditEntry(
                    UuidV7.generate(),
                    "core",
                    "admin.bootstrap",
                    "user",
                    userId,
                    SystemActors.SYSTEM,
                    null,
                    AuditOutcome.SUCCESS,
                    Map.of(
                            "email", emailNormalized,
                            "createdUser", createdUser,
                            "roleAssigned", roleAssigned
                    )
            ));
        }
    }
}
