package com.enterprise.itsm.shared.config;

import com.enterprise.itsm.shared.api.ApiError;
import com.enterprise.itsm.shared.api.ApiErrorResponse;
import com.enterprise.itsm.shared.api.Meta;
import com.enterprise.itsm.shared.api.TraceIdFilter;
import com.enterprise.itsm.shared.error.ErrorCode;
import com.enterprise.itsm.shared.security.BearerTokenAuthenticationFilter;
import com.enterprise.itsm.shared.security.BearerTokenAuthenticator;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.servlet.LocaleResolver;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            BearerTokenAuthenticator bearerTokenAuthenticator,
            JsonMapper jsonMapper,
            MessageSource messageSource,
            LocaleResolver localeResolver
    ) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(
                        new BearerTokenAuthenticationFilter(bearerTokenAuthenticator),
                        UsernamePasswordAuthenticationFilter.class
                )
                .exceptionHandling(eh -> eh.authenticationEntryPoint((request, response, authException) -> {
                    Locale locale = localeResolver.resolveLocale(request);
                    String traceId = TraceIdFilter.currentTraceId(request);
                    String message = messageSource.getMessage(ErrorCode.UNAUTHENTICATED.messageKey(), null, locale);
                    String detail = messageSource.getMessage("error.detail.unauthenticated", null, locale);
                    ApiErrorResponse body = new ApiErrorResponse(
                            List.of(new ApiError(ErrorCode.UNAUTHENTICATED, null, detail)),
                            message,
                            HttpStatus.UNAUTHORIZED.value(),
                            Meta.of(traceId)
                    );
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    jsonMapper.writeValue(response.getOutputStream(), body);
                }))
                .build();
    }
}
