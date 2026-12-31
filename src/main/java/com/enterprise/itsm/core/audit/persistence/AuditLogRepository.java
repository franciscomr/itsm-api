package com.enterprise.itsm.core.audit.persistence;

import com.enterprise.itsm.core.audit.application.AuditEntry;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class AuditLogRepository {

    private static final String INSERT_SQL = """
            INSERT INTO audit_logs (
                id, trace_id, module, action, entity_type, entity_id,
                actor_user_id, client_ip, outcome, details, occurred_at
            ) VALUES (
                :id, :traceId, :module, :action, :entityType, :entityId,
                :actorUserId, :clientIp, :outcome, CAST(:details AS jsonb), :occurredAt
            )
            """;

    private final JdbcClient jdbcClient;
    private final JsonMapper jsonMapper;

    public AuditLogRepository(JdbcClient jdbcClient, JsonMapper jsonMapper) {
        this.jdbcClient = jdbcClient;
        this.jsonMapper = jsonMapper;
    }

    public void insert(UUID id, AuditEntry entry, Instant occurredAt) {
        Map<String, Object> details = entry.details() == null ? Map.of() : entry.details();
        String detailsJson = jsonMapper.writeValueAsString(details);
        jdbcClient.sql(INSERT_SQL)
                .param("id", id)
                .param("traceId", entry.traceId())
                .param("module", entry.module())
                .param("action", entry.action())
                .param("entityType", entry.entityType())
                .param("entityId", entry.entityId())
                .param("actorUserId", entry.actorUserId())
                .param("clientIp", entry.clientIp())
                .param("outcome", entry.outcome().name())
                .param("details", detailsJson)
                .param("occurredAt", OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC))
                .update();
    }
}
