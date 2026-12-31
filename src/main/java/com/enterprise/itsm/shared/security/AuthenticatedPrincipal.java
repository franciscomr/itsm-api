package com.enterprise.itsm.shared.security;

import java.util.UUID;

public record AuthenticatedPrincipal(
        UUID userId,
        UUID employeeId,
        String email,
        UUID tokenId,
        String clientIp
) {
}
