package com.enterprise.itsm.core.identity.application;

import com.enterprise.itsm.core.audit.application.AuditEntry;
import com.enterprise.itsm.core.audit.application.AuditOutcome;
import com.enterprise.itsm.core.audit.application.AuditService;
import com.enterprise.itsm.core.identity.application.AuthModels.EmployeeView;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginInvalidCredentials;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginOutcome;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginRateLimited;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginSucceeded;
import com.enterprise.itsm.core.identity.application.AuthModels.MeResult;
import com.enterprise.itsm.core.identity.application.AuthModels.PermissionView;
import com.enterprise.itsm.core.identity.application.AuthModels.RoleAssignmentView;
import com.enterprise.itsm.core.identity.application.AuthModels.ScopeView;
import com.enterprise.itsm.core.identity.application.AuthModels.UserView;
import com.enterprise.itsm.core.identity.domain.AccessToken;
import com.enterprise.itsm.core.identity.persistence.AccessTokenJpaRepository;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository.EmployeeRow;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository.LoginAttemptRow;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository.PermissionScopeRow;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository.RoleAssignmentRow;
import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository.UserRow;
import com.enterprise.itsm.shared.config.ItsmProperties;
import com.enterprise.itsm.shared.error.ApiException;
import com.enterprise.itsm.shared.error.ErrorCode;
import com.enterprise.itsm.shared.security.AuthenticatedPrincipal;
import com.enterprise.itsm.shared.util.UuidV7;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthTransactionService {

    private final AuthJdbcRepository authJdbcRepository;
    private final AccessTokenJpaRepository accessTokenJpaRepository;
    private final TokenService tokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final ItsmProperties properties;
    private final Clock clock;

    private volatile String dummyPasswordHash;

    public AuthTransactionService(
            AuthJdbcRepository authJdbcRepository,
            AccessTokenJpaRepository accessTokenJpaRepository,
            TokenService tokenService,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            ItsmProperties properties,
            Clock clock
    ) {
        this.authJdbcRepository = authJdbcRepository;
        this.accessTokenJpaRepository = accessTokenJpaRepository;
        this.tokenService = tokenService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public LoginOutcome attemptLogin(String emailNormalized, String rawPassword, String clientIp, UUID traceId) {
        Instant now = nowMicros();
        long lockKey = AdvisoryLockKeys.loginAttempt(emailNormalized, clientIp);
        if (!authJdbcRepository.tryAcquireLoginLock(lockKey)) {
            return new LoginRateLimited(null, "lock_contention");
        }

        Optional<LoginAttemptRow> attemptOpt = authJdbcRepository.findLoginAttempt(emailNormalized, clientIp);
        if (attemptOpt.isPresent()) {
            Instant lockedUntil = attemptOpt.get().lockedUntil();
            if (lockedUntil != null && lockedUntil.isAfter(now)) {
                return new LoginRateLimited(null, "locked");
            }
        }

        Optional<UserRow> userOpt = authJdbcRepository.findActiveUserByEmail(emailNormalized);
        if (userOpt.isEmpty()) {
            passwordEncoder.matches(rawPassword, getDummyPasswordHash());
            authJdbcRepository.recordFailedAttempt(
                    emailNormalized, clientIp, now, properties.security().loginLockDuration());
            return new LoginInvalidCredentials(null, "user_not_found");
        }

        UserRow user = userOpt.get();
        if (!passwordEncoder.matches(rawPassword, user.passwordHash())) {
            authJdbcRepository.recordFailedAttempt(
                    emailNormalized, clientIp, now, properties.security().loginLockDuration());
            return new LoginInvalidCredentials(user.id(), "bad_password");
        }

        if (user.employeeId() != null) {
            boolean employeeActive = authJdbcRepository.isEmployeeActive(user.employeeId()).orElse(false);
            if (!employeeActive) {
                authJdbcRepository.recordFailedAttempt(
                        emailNormalized, clientIp, now, properties.security().loginLockDuration());
                return new LoginInvalidCredentials(user.id(), "employee_inactive");
            }
        }

        List<RoleAssignmentRow> activeRoles = authJdbcRepository.findActiveRolesForUser(user.id());
        if (activeRoles.isEmpty()) {
            authJdbcRepository.recordFailedAttempt(
                    emailNormalized, clientIp, now, properties.security().loginLockDuration());
            return new LoginInvalidCredentials(user.id(), "no_active_role");
        }

        authJdbcRepository.clearLoginAttempt(emailNormalized, clientIp);

        String rawToken = tokenService.generateOpaqueToken();
        String tokenHash = tokenService.hashToken(rawToken);
        Instant expiresAt = now.plus(properties.security().tokenTtl());
        UUID tokenId = UuidV7.generate();
        String auditClientIp = clientIp.isEmpty() ? null : clientIp;

        AccessToken token = AccessToken.issue(tokenId, user.id(), tokenHash, expiresAt, auditClientIp, now);
        accessTokenJpaRepository.saveAndFlush(token);

        auditService.record(new AuditEntry(
                traceId,
                "core",
                "auth.login",
                "user",
                user.id(),
                user.id(),
                auditClientIp,
                AuditOutcome.SUCCESS,
                Map.of("tokenId", tokenId.toString())
        ));

        return new LoginSucceeded(rawToken, expiresAt, toUserView(user, activeRoles));
    }

    @Transactional
    public void logout(AuthenticatedPrincipal principal, UUID traceId) {
        Instant now = nowMicros();
        authJdbcRepository.revokeToken(principal.tokenId(), principal.userId(), now);
        auditService.record(new AuditEntry(
                traceId,
                "core",
                "auth.logout",
                "access_token",
                principal.tokenId(),
                principal.userId(),
                principal.clientIp(),
                AuditOutcome.SUCCESS,
                Map.of()
        ));
    }

    @Transactional
    public void revokeAll(AuthenticatedPrincipal principal, UUID traceId) {
        Instant now = nowMicros();
        int revokedCount = authJdbcRepository.revokeAllTokensForUser(principal.userId(), now);
        auditService.record(new AuditEntry(
                traceId,
                "core",
                "auth.revoke_all",
                "user",
                principal.userId(),
                principal.userId(),
                principal.clientIp(),
                AuditOutcome.SUCCESS,
                Map.of("revokedCount", revokedCount)
        ));
    }

    @Transactional(readOnly = true)
    public MeResult me(AuthenticatedPrincipal principal) {
        UserRow user = authJdbcRepository.findUserById(principal.userId())
                .orElseThrow(() -> new ApiException(
                        ErrorCode.UNAUTHENTICATED, null, "error.detail.unauthenticated"));
        List<RoleAssignmentRow> activeRoles = authJdbcRepository.findActiveRolesForUser(user.id());
        EmployeeView employee = user.employeeId() == null
                ? null
                : authJdbcRepository.findEmployeeById(user.employeeId())
                        .map(AuthTransactionService::toEmployeeView)
                        .orElse(null);
        List<PermissionView> permissions = groupPermissions(
                authJdbcRepository.findEffectivePermissionsForUser(user.id()));
        return new MeResult(toUserView(user, activeRoles), employee, permissions);
    }

    private String getDummyPasswordHash() {
        String existing = dummyPasswordHash;
        if (existing == null) {
            existing = passwordEncoder.encode("itsm-timing-equalization-placeholder");
            dummyPasswordHash = existing;
        }
        return existing;
    }

    private Instant nowMicros() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static UserView toUserView(UserRow user, List<RoleAssignmentRow> roles) {
        List<RoleAssignmentView> roleViews = roles.stream()
                .map(r -> new RoleAssignmentView(r.roleId(), r.roleCode(), r.scopeType(), r.scopeLocationId()))
                .toList();
        return new UserView(
                user.id(),
                user.employeeId(),
                user.email(),
                user.active(),
                user.createdAt(),
                user.updatedAt(),
                user.createdBy(),
                user.updatedBy(),
                roleViews
        );
    }

    private static EmployeeView toEmployeeView(EmployeeRow e) {
        return new EmployeeView(
                e.id(),
                e.employeeNumber(),
                e.firstName(),
                e.lastName(),
                e.email(),
                e.departmentId(),
                e.positionId(),
                e.locationId(),
                e.active(),
                e.createdAt(),
                e.updatedAt(),
                e.createdBy(),
                e.updatedBy()
        );
    }

    private static List<PermissionView> groupPermissions(List<PermissionScopeRow> rows) {
        Map<String, List<ScopeView>> grouped = new LinkedHashMap<>();
        for (PermissionScopeRow row : rows) {
            grouped.computeIfAbsent(row.permissionCode(), ignored -> new ArrayList<>())
                    .add(new ScopeView(row.scopeType(), row.scopeLocationId()));
        }
        return grouped.entrySet().stream()
                .map(entry -> new PermissionView(entry.getKey(), List.copyOf(entry.getValue())))
                .toList();
    }
}
