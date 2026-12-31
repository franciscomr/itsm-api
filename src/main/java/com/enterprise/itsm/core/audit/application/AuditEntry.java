package com.enterprise.itsm.core.audit.application;

import java.util.Map;
import java.util.UUID;

public record AuditEntry(
        UUID traceId,
        String module,
        String action,
        String entityType,
        UUID entityId,
        UUID actorUserId,
        String clientIp,
        AuditOutcome outcome,
        Map<String, Object> details
) {
}
