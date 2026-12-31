package com.enterprise.itsm.shared.security;

import java.util.Optional;

public interface BearerTokenAuthenticator {

    Optional<AuthenticatedPrincipal> authenticate(String rawToken, String clientIp);
}
