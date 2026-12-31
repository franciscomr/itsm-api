package com.enterprise.itsm.core.identity.persistence;

import com.enterprise.itsm.shared.util.UuidV7;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AuthJdbcRepository {

    public record LoginAttemptRow(int failedCount, Instant lockedUntil) {
    }

    public record UserRow(
            UUID id,
            UUID employeeId,
            String email,
            String passwordHash,
            boolean active,
            Instant createdAt,
            Instant updatedAt,
            UUID createdBy,
            UUID updatedBy
    ) {
    }

    public record RoleAssignmentRow(
            UUID roleId,
            String roleCode,
            String scopeType,
            UUID scopeLocationId
    ) {
    }

    public record PermissionScopeRow(
            String permissionCode,
            String scopeType,
            UUID scopeLocationId
    ) {
    }

    public record EmployeeRow(
            UUID id,
            String employeeNumber,
            String firstName,
            String lastName,
            String email,
            UUID departmentId,
            UUID positionId,
            UUID locationId,
            boolean active,
            Instant createdAt,
            Instant updatedAt,
            UUID createdBy,
            UUID updatedBy
    ) {
    }

    public record TokenPrincipalRow(
            UUID userId,
            UUID employeeId,
            String email,
            UUID tokenId
    ) {
    }

    private final JdbcClient jdbcClient;

    public AuthJdbcRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public boolean tryAcquireLoginLock(long lockKey) {
        Boolean acquired = jdbcClient.sql("SELECT pg_try_advisory_xact_lock(:key)")
                .param("key", lockKey)
                .query(Boolean.class)
                .single();
        return Boolean.TRUE.equals(acquired);
    }

    public void acquireAdvisoryLock(long lockKey) {
        jdbcClient.sql("SELECT pg_advisory_xact_lock(:key)")
                .param("key", lockKey)
                .query(Object.class)
                .optional();
    }

    public Optional<LoginAttemptRow> findLoginAttempt(String emailNormalized, String clientIp) {
        return jdbcClient.sql("""
                        SELECT failed_count, locked_until
                        FROM login_attempts
                        WHERE email_normalized = :email AND client_ip = :ip
                        """)
                .param("email", emailNormalized)
                .param("ip", clientIp)
                .query((rs, rowNum) -> new LoginAttemptRow(
                        rs.getInt("failed_count"),
                        getInstant(rs, "locked_until")
                ))
                .optional();
    }

    public LoginAttemptRow recordFailedAttempt(
            String emailNormalized,
            String clientIp,
            Instant now,
            Duration maxLockDuration
    ) {
        return jdbcClient.sql("""
                        INSERT INTO login_attempts (email_normalized, client_ip, failed_count, last_failed_at, locked_until)
                        VALUES (:email, :ip, 1, :now, NULL)
                        ON CONFLICT (email_normalized, client_ip) DO UPDATE SET
                            failed_count = login_attempts.failed_count + 1,
                            last_failed_at = :now,
                            locked_until = CASE
                                WHEN login_attempts.failed_count + 1 <= 2 THEN NULL
                                WHEN login_attempts.failed_count + 1 = 3 THEN :lock3
                                WHEN login_attempts.failed_count + 1 = 4 THEN :lock4
                                WHEN login_attempts.failed_count + 1 = 5 THEN :lock5
                                ELSE :lock6
                            END
                        RETURNING failed_count, locked_until
                        """)
                .param("email", emailNormalized)
                .param("ip", clientIp)
                .param("now", toUtc(now))
                .param("lock3", toUtc(now.plusSeconds(2)))
                .param("lock4", toUtc(now.plusSeconds(4)))
                .param("lock5", toUtc(now.plusSeconds(8)))
                .param("lock6", toUtc(now.plus(maxLockDuration)))
                .query((rs, rowNum) -> new LoginAttemptRow(
                        rs.getInt("failed_count"),
                        getInstant(rs, "locked_until")
                ))
                .single();
    }

    public void clearLoginAttempt(String emailNormalized, String clientIp) {
        jdbcClient.sql("DELETE FROM login_attempts WHERE email_normalized = :email AND client_ip = :ip")
                .param("email", emailNormalized)
                .param("ip", clientIp)
                .update();
    }

    public Optional<UserRow> findActiveUserByEmail(String emailNormalized) {
        return jdbcClient.sql("""
                        SELECT id, employee_id, email, password_hash, active,
                               created_at, updated_at, created_by, updated_by
                        FROM users
                        WHERE LOWER(email) = :email AND active = TRUE
                        """)
                .param("email", emailNormalized)
                .query((rs, rowNum) -> mapUser(rs))
                .optional();
    }

    public Optional<UserRow> findUserById(UUID userId) {
        return jdbcClient.sql("""
                        SELECT id, employee_id, email, password_hash, active,
                               created_at, updated_at, created_by, updated_by
                        FROM users
                        WHERE id = :id
                        """)
                .param("id", userId)
                .query((rs, rowNum) -> mapUser(rs))
                .optional();
    }

    public Optional<Boolean> isEmployeeActive(UUID employeeId) {
        return jdbcClient.sql("SELECT active FROM employees WHERE id = :id")
                .param("id", employeeId)
                .query(Boolean.class)
                .optional();
    }

    public Optional<EmployeeRow> findEmployeeById(UUID employeeId) {
        return jdbcClient.sql("""
                        SELECT id, employee_number, first_name, last_name, email,
                               department_id, position_id, location_id, active,
                               created_at, updated_at, created_by, updated_by
                        FROM employees
                        WHERE id = :id
                        """)
                .param("id", employeeId)
                .query((rs, rowNum) -> new EmployeeRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("employee_number"),
                        rs.getString("first_name"),
                        rs.getString("last_name"),
                        rs.getString("email"),
                        rs.getObject("department_id", UUID.class),
                        rs.getObject("position_id", UUID.class),
                        rs.getObject("location_id", UUID.class),
                        rs.getBoolean("active"),
                        getInstant(rs, "created_at"),
                        getInstant(rs, "updated_at"),
                        rs.getObject("created_by", UUID.class),
                        rs.getObject("updated_by", UUID.class)
                ))
                .optional();
    }

    public List<RoleAssignmentRow> findActiveRolesForUser(UUID userId) {
        return jdbcClient.sql("""
                        SELECT r.id AS role_id, r.code AS role_code, ur.scope_type, ur.scope_location_id
                        FROM user_roles ur
                        JOIN roles r ON r.id = ur.role_id
                        WHERE ur.user_id = :userId AND r.active = TRUE
                        ORDER BY r.code, ur.scope_type, ur.scope_location_id NULLS FIRST
                        """)
                .param("userId", userId)
                .query((rs, rowNum) -> new RoleAssignmentRow(
                        rs.getObject("role_id", UUID.class),
                        rs.getString("role_code"),
                        rs.getString("scope_type"),
                        rs.getObject("scope_location_id", UUID.class)
                ))
                .list();
    }

    public List<PermissionScopeRow> findEffectivePermissionsForUser(UUID userId) {
        return jdbcClient.sql("""
                        SELECT DISTINCT p.code AS permission_code, ur.scope_type, ur.scope_location_id
                        FROM user_roles ur
                        JOIN roles r ON r.id = ur.role_id AND r.active = TRUE
                        JOIN role_permissions rp ON rp.role_id = r.id
                        JOIN permissions p ON p.id = rp.permission_id
                        WHERE ur.user_id = :userId
                        ORDER BY p.code, ur.scope_type, ur.scope_location_id NULLS FIRST
                        """)
                .param("userId", userId)
                .query((rs, rowNum) -> new PermissionScopeRow(
                        rs.getString("permission_code"),
                        rs.getString("scope_type"),
                        rs.getObject("scope_location_id", UUID.class)
                ))
                .list();
    }

    public Optional<TokenPrincipalRow> findValidToken(String tokenHash, Instant now) {
        return jdbcClient.sql("""
                        SELECT u.id AS user_id, u.employee_id, u.email, t.id AS token_id
                        FROM access_tokens t
                        JOIN users u ON u.id = t.user_id
                        LEFT JOIN employees e ON e.id = u.employee_id
                        WHERE t.token_hash = :tokenHash
                          AND t.revoked_at IS NULL
                          AND t.expires_at > :now
                          AND u.active = TRUE
                          AND (u.employee_id IS NULL OR e.active = TRUE)
                          AND EXISTS (
                              SELECT 1
                              FROM user_roles ur
                              JOIN roles r ON r.id = ur.role_id
                              WHERE ur.user_id = u.id AND r.active = TRUE
                          )
                        """)
                .param("tokenHash", tokenHash)
                .param("now", toUtc(now))
                .query((rs, rowNum) -> new TokenPrincipalRow(
                        rs.getObject("user_id", UUID.class),
                        rs.getObject("employee_id", UUID.class),
                        rs.getString("email"),
                        rs.getObject("token_id", UUID.class)
                ))
                .optional();
    }

    public int revokeToken(UUID tokenId, UUID userId, Instant now) {
        return jdbcClient.sql("""
                        UPDATE access_tokens
                        SET revoked_at = :now
                        WHERE id = :tokenId AND user_id = :userId AND revoked_at IS NULL
                        """)
                .param("now", toUtc(now))
                .param("tokenId", tokenId)
                .param("userId", userId)
                .update();
    }

    public int revokeAllTokensForUser(UUID userId, Instant now) {
        return jdbcClient.sql("""
                        UPDATE access_tokens
                        SET revoked_at = :now
                        WHERE user_id = :userId AND revoked_at IS NULL
                        """)
                .param("now", toUtc(now))
                .param("userId", userId)
                .update();
    }

    public int deleteExpiredTokens(Instant now) {
        return jdbcClient.sql("DELETE FROM access_tokens WHERE expires_at <= :now")
                .param("now", toUtc(now))
                .update();
    }

    public int deleteStaleLoginAttempts(Instant cutoff) {
        return jdbcClient.sql("DELETE FROM login_attempts WHERE last_failed_at <= :cutoff")
                .param("cutoff", toUtc(cutoff))
                .update();
    }

    public long countEffectiveAdmins() {
        Long count = jdbcClient.sql("""
                        SELECT COUNT(DISTINCT u.id)
                        FROM users u
                        JOIN user_roles ur ON ur.user_id = u.id
                        JOIN roles r ON r.id = ur.role_id
                        LEFT JOIN employees e ON e.id = u.employee_id
                        WHERE u.active = TRUE
                          AND r.code = 'ADMIN'
                          AND r.active = TRUE
                          AND ur.scope_type = 'GLOBAL'
                          AND (u.employee_id IS NULL OR e.active = TRUE)
                        """)
                .query(Long.class)
                .single();
        return count == null ? 0L : count;
    }

    public Optional<UUID> findActiveAdminRoleId() {
        return jdbcClient.sql("SELECT id FROM roles WHERE code = 'ADMIN' AND active = TRUE")
                .query(UUID.class)
                .optional();
    }

    public boolean assignGlobalAdminRoleIfAbsent(UUID userId, UUID roleId, Instant now, UUID actorId) {
        int inserted = jdbcClient.sql("""
                        INSERT INTO user_roles (id, user_id, role_id, scope_type, scope_location_id, created_at, created_by)
                        VALUES (:id, :userId, :roleId, 'GLOBAL', NULL, :now, :actorId)
                        ON CONFLICT ON CONSTRAINT uq_user_role_scope DO NOTHING
                        """)
                .param("id", UuidV7.generate())
                .param("userId", userId)
                .param("roleId", roleId)
                .param("now", toUtc(now))
                .param("actorId", actorId)
                .update();
        return inserted > 0;
    }

    private static UserRow mapUser(ResultSet rs) throws SQLException {
        return new UserRow(
                rs.getObject("id", UUID.class),
                rs.getObject("employee_id", UUID.class),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getBoolean("active"),
                getInstant(rs, "created_at"),
                getInstant(rs, "updated_at"),
                rs.getObject("created_by", UUID.class),
                rs.getObject("updated_by", UUID.class)
        );
    }

    private static OffsetDateTime toUtc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant getInstant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime odt = rs.getObject(column, OffsetDateTime.class);
        return odt == null ? null : odt.toInstant();
    }
}
