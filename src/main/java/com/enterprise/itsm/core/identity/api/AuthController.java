package com.enterprise.itsm.core.identity.api;

import com.enterprise.itsm.core.identity.api.AuthDtos.LoginRequest;
import com.enterprise.itsm.core.identity.api.AuthDtos.LoginResponse;
import com.enterprise.itsm.core.identity.api.AuthDtos.MeResponse;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginResult;
import com.enterprise.itsm.core.identity.application.AuthModels.MeResult;
import com.enterprise.itsm.core.identity.application.AuthService;
import com.enterprise.itsm.shared.api.ApiResponse;
import com.enterprise.itsm.shared.api.Meta;
import com.enterprise.itsm.shared.api.TraceIdFilter;
import com.enterprise.itsm.shared.security.Authenticated;
import com.enterprise.itsm.shared.security.AuthenticatedPrincipal;
import com.enterprise.itsm.shared.security.PublicEndpoint;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final MessageSource messageSource;

    public AuthController(AuthService authService, MessageSource messageSource) {
        this.authService = authService;
        this.messageSource = messageSource;
    }

    @PostMapping("/login")
    @PublicEndpoint
    public ApiResponse<LoginResponse> login(
            @Valid @RequestBody LoginRequest body,
            HttpServletRequest request,
            Locale locale
    ) {
        String traceId = TraceIdFilter.currentTraceId(request);
        LoginResult result = authService.login(
                body.email(),
                body.password(),
                request.getRemoteAddr(),
                UUID.fromString(traceId)
        );
        return ok(LoginResponse.from(result), traceId, locale);
    }

    @PostMapping("/logout")
    @Authenticated
    public ApiResponse<Void> logout(
            Authentication authentication,
            HttpServletRequest request,
            Locale locale
    ) {
        String traceId = TraceIdFilter.currentTraceId(request);
        authService.logout(principal(authentication), UUID.fromString(traceId));
        return ok(null, traceId, locale);
    }

    @PostMapping("/revoke-all")
    @Authenticated
    public ApiResponse<Void> revokeAll(
            Authentication authentication,
            HttpServletRequest request,
            Locale locale
    ) {
        String traceId = TraceIdFilter.currentTraceId(request);
        authService.revokeAll(principal(authentication), UUID.fromString(traceId));
        return ok(null, traceId, locale);
    }

    @GetMapping("/me")
    @Authenticated
    public ApiResponse<MeResponse> me(
            Authentication authentication,
            HttpServletRequest request,
            Locale locale
    ) {
        String traceId = TraceIdFilter.currentTraceId(request);
        MeResult result = authService.me(principal(authentication));
        return ok(MeResponse.from(result), traceId, locale);
    }

    private <T> ApiResponse<T> ok(T data, String traceId, Locale locale) {
        String message = messageSource.getMessage("api.success", null, locale);
        return ApiResponse.of(data, message, HttpStatus.OK.value(), Meta.of(traceId));
    }

    private static AuthenticatedPrincipal principal(Authentication authentication) {
        return (AuthenticatedPrincipal) authentication.getPrincipal();
    }
}
