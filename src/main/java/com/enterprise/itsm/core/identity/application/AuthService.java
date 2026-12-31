package com.enterprise.itsm.core.identity.application;

import com.enterprise.itsm.core.audit.application.AuditEntry;
import com.enterprise.itsm.core.audit.application.AuditOutcome;
import com.enterprise.itsm.core.audit.application.AuditService;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginInvalidCredentials;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginOutcome;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginRateLimited;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginResult;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginSucceeded;
import com.enterprise.itsm.core.identity.application.AuthModels.MeResult;
import com.enterprise.itsm.shared.error.ApiException;
import com.enterprise.itsm.shared.error.ErrorCode;
import com.enterprise.itsm.shared.security.AuthenticatedPrincipal;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private static final int MAX_EMAIL_LENGTH = 180;
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final int MAX_IP_LENGTH = 45;

    private final AuthTransactionService authTransactionService;
    private final AuditService auditService;

    public AuthService(AuthTransactionService authTransactionService, AuditService auditService) {
        this.authTransactionService = authTransactionService;
        this.auditService = auditService;
    }

    public LoginResult login(String rawEmail, String rawPassword, String rawClientIp, UUID traceId) {
        if (rawEmail.length() > MAX_EMAIL_LENGTH) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "email", "error.detail.email_too_long");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "password", "error.detail.password_too_long");
        }

        String emailNormalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        String clientIp = normalizeIp(rawClientIp);
        String auditClientIp = clientIp.isEmpty() ? null : clientIp;

        LoginOutcome outcome = authTransactionService.attemptLogin(emailNormalized, rawPassword, clientIp, traceId);

        return switch (outcome) {
            case LoginSucceeded s -> new LoginResult(s.accessToken(), s.expiresAt(), s.user());
            case LoginInvalidCredentials f -> {
                auditService.record(new AuditEntry(
                        traceId,
                        "core",
                        "auth.login",
                        "user",
                        f.userId(),
                        f.userId(),
                        auditClientIp,
                        AuditOutcome.FAILURE,
                        Map.of("email", emailNormalized, "reason", f.reason())
                ));
                throw new ApiException(ErrorCode.UNAUTHENTICATED, null, "error.detail.invalid_credentials");
            }
            case LoginRateLimited r -> {
                auditService.record(new AuditEntry(
                        traceId,
                        "core",
                        "auth.login",
                        "user",
                        r.userId(),
                        r.userId(),
                        auditClientIp,
                        AuditOutcome.DENIED,
                        Map.of("email", emailNormalized, "reason", r.reason())
                ));
                throw new ApiException(ErrorCode.RATE_LIMIT_EXCEEDED, null, "error.detail.rate_limit_exceeded");
            }
        };
    }

    public void logout(AuthenticatedPrincipal principal, UUID traceId) {
        authTransactionService.logout(principal, traceId);
    }

    public void revokeAll(AuthenticatedPrincipal principal, UUID traceId) {
        authTransactionService.revokeAll(principal, traceId);
    }

    public MeResult me(AuthenticatedPrincipal principal) {
        return authTransactionService.me(principal);
    }

    private static String normalizeIp(String rawClientIp) {
        if (rawClientIp == null || rawClientIp.isBlank()) {
            return "";
        }
        String trimmed = rawClientIp.trim();
        return trimmed.length() > MAX_IP_LENGTH ? trimmed.substring(0, MAX_IP_LENGTH) : trimmed;
    }
}
