package com.enterprise.itsm.core.identity.application;

import com.enterprise.itsm.core.identity.persistence.AuthJdbcRepository;
import com.enterprise.itsm.shared.security.AuthenticatedPrincipal;
import com.enterprise.itsm.shared.security.BearerTokenAuthenticator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class TokenService implements BearerTokenAuthenticator {

    private static final int TOKEN_BYTES = 32; // 256 bits
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL_NO_PAD = Base64.getUrlEncoder().withoutPadding();

    private final AuthJdbcRepository authJdbcRepository;
    private final Clock clock;

    public TokenService(AuthJdbcRepository authJdbcRepository, Clock clock) {
        this.authJdbcRepository = authJdbcRepository;
        this.clock = clock;
    }

    public String generateOpaqueToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return BASE64_URL_NO_PAD.encodeToString(bytes);
    }

    public String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    @Override
    public Optional<AuthenticatedPrincipal> authenticate(String rawToken, String clientIp) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String tokenHash = hashToken(rawToken);
        return authJdbcRepository.findValidToken(tokenHash, now)
                .map(row -> new AuthenticatedPrincipal(
                        row.userId(),
                        row.employeeId(),
                        row.email(),
                        row.tokenId(),
                        clientIp
                ));
    }
}
