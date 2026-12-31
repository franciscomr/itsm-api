package com.enterprise.itsm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.enterprise.itsm.shared.util.SystemActors;
import com.enterprise.itsm.shared.util.UuidV7;
import com.enterprise.itsm.support.TestcontainersConfig;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfig.class)
class CoreSchemaMigrationTest {

    private static final OffsetDateTime NOW = OffsetDateTime.ofInstant(Instant.parse("2026-12-31T16:00:00Z"), ZoneOffset.UTC);

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void cleanup() {
        jdbc.sql("DELETE FROM access_tokens").update();
        jdbc.sql("DELETE FROM login_attempts").update();
        jdbc.sql("DELETE FROM user_roles").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM employees").update();
        jdbc.sql("DELETE FROM positions").update();
        jdbc.sql("DELETE FROM departments").update();
        jdbc.sql("DELETE FROM locations").update();
        jdbc.sql("DELETE FROM roles WHERE code <> 'ADMIN' OR NOT active").update();
    }

    @Test
    void seedCreatesSevenPermissionsAndAdminRole() {
        Integer permissions = jdbc.sql("SELECT COUNT(*) FROM permissions").query(Integer.class).single();
        Integer adminPermissions = jdbc.sql("""
                SELECT COUNT(*) FROM role_permissions rp
                JOIN roles r ON r.id = rp.role_id
                WHERE r.code = 'ADMIN'
                """).query(Integer.class).single();

        assertThat(permissions).isEqualTo(7);
        assertThat(adminPermissions).isEqualTo(7);
    }

    @Test
    void auditLogsRejectsUpdateDeleteAndInvalidOutcome() {
        UUID id = UuidV7.generate();
        insertAuditLog(id, "SUCCESS");

        assertThatThrownBy(() -> jdbc.sql("UPDATE audit_logs SET action = 'TAMPERED' WHERE id = :id")
                .param("id", id)
                .update())
                .hasMessageContaining("solo inserción");

        assertThatThrownBy(() -> jdbc.sql("DELETE FROM audit_logs WHERE id = :id")
                .param("id", id)
                .update())
                .hasMessageContaining("solo inserción");

        assertThatThrownBy(() -> insertAuditLog(UuidV7.generate(), "UNKNOWN"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void locationsEnforceCheckAndUniqueActiveCode() {
        UUID first = insertLocation("LOC-1", "SITE", true);

        assertThat(first).isNotNull();
        assertThatThrownBy(() -> insertLocation("LOC-1", "SITE", true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(insertLocation("LOC-1", "SITE", false)).isNotNull();

        assertThatThrownBy(() -> insertLocation("LOC-BAD", "INVALID", true))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void employeesEnforceCompositePositionDepartmentFkAndActiveUniqueness() {
        UUID locId = insertLocation("LOC-EMP", "SITE", true);
        UUID deptA = insertDepartment("DEPT-A", true);
        UUID deptB = insertDepartment("DEPT-B", true);
        UUID posA = insertPosition(deptA, "POS-A", true);
        UUID posB = insertPosition(deptB, "POS-B", true);

        assertThatThrownBy(() -> insertEmployee("E-BAD", "bad@example.com", deptA, posB, locId, true))
                .isInstanceOf(DataIntegrityViolationException.class);

        insertEmployee("E-1", "Ana@Example.com", deptA, posA, locId, true);

        assertThatThrownBy(() -> insertEmployee("E-1", "other@example.com", deptA, posA, locId, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertEmployee("E-2", "ana@example.com", deptA, posA, locId, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(insertEmployee("E-1", "ana@example.com", deptA, posA, locId, false)).isNotNull();
    }

    @Test
    void usersEnforceUniqueActiveEmailAndEmployee() {
        UUID locId = insertLocation("LOC-USR", "SITE", true);
        UUID deptId = insertDepartment("DEPT-U", true);
        UUID posId = insertPosition(deptId, "POS-U", true);
        UUID empId = insertEmployee("E-U1", "emp@example.com", deptId, posId, locId, true);

        insertUser("User@Example.com", empId, true);

        assertThatThrownBy(() -> insertUser("user@example.com", null, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertUser("other@example.com", empId, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(insertUser("user@example.com", empId, false)).isNotNull();
    }

    @Test
    void userRolesEnforceScopeCheckAndNullsNotDistinct() {
        UUID locId = insertLocation("LOC-SCOPE", "SITE", true);
        UUID userId = insertUser("scope@example.com", null, true);
        UUID roleId = jdbc.sql("SELECT id FROM roles WHERE code = 'ADMIN'").query(UUID.class).single();

        assertThatThrownBy(() -> insertUserRole(userId, roleId, "GLOBAL", locId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertUserRole(userId, roleId, "LOCATION", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertUserRole(userId, roleId, "OTHER", null))
                .isInstanceOf(DataIntegrityViolationException.class);

        insertUserRole(userId, roleId, "GLOBAL", null);
        assertThatThrownBy(() -> insertUserRole(userId, roleId, "GLOBAL", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void departmentsPositionsRolesTokensAndLoginAttemptsEnforceConstraints() {
        UUID deptId = insertDepartment("DEPT-1", true);
        assertThatThrownBy(() -> insertDepartment("DEPT-1", true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(insertDepartment("DEPT-1", false)).isNotNull();

        insertPosition(deptId, "POS-1", true);
        assertThatThrownBy(() -> insertPosition(deptId, "POS-1", true))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> insertRole("ADMIN", true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(insertRole("ADMIN", false)).isNotNull();

        UUID userId = insertUser("tok@example.com", null, true);
        String hash = "a".repeat(64);
        insertToken(userId, hash);
        assertThatThrownBy(() -> insertToken(userId, hash))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO login_attempts (email_normalized, client_ip, failed_count, last_failed_at)
                VALUES ('x@example.com', '127.0.0.1', 0, :now)
                """).param("now", NOW).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insertAuditLog(UUID id, String outcome) {
        jdbc.sql("""
                INSERT INTO audit_logs (id, trace_id, module, action, entity_type, outcome, occurred_at)
                VALUES (:id, :traceId, 'core', 'TEST', 'Test', :outcome, :now)
                """)
                .param("id", id)
                .param("traceId", UuidV7.generate())
                .param("outcome", outcome)
                .param("now", NOW)
                .update();
    }

    private UUID insertLocation(String code, String type, boolean active) {
        UUID id = UuidV7.generate();
        jdbc.sql("""
                INSERT INTO locations (id, code, name, location_type, is_stockroom, active,
                                       created_at, updated_at, created_by, updated_by)
                VALUES (:id, :code, :name, :type, false, :active, :now, :now, :actor, :actor)
                """)
                .param("id", id).param("code", code).param("name", code)
                .param("type", type).param("active", active)
                .param("now", NOW).param("actor", SystemActors.SYSTEM)
                .update();
        return id;
    }

    private UUID insertDepartment(String code, boolean active) {
        UUID id = UuidV7.generate();
        jdbc.sql("""
                INSERT INTO departments (id, code, name, active, created_at, updated_at, created_by, updated_by)
                VALUES (:id, :code, :name, :active, :now, :now, :actor, :actor)
                """)
                .param("id", id).param("code", code).param("name", code)
                .param("active", active).param("now", NOW).param("actor", SystemActors.SYSTEM)
                .update();
        return id;
    }

    private UUID insertPosition(UUID departmentId, String code, boolean active) {
        UUID id = UuidV7.generate();
        jdbc.sql("""
                INSERT INTO positions (id, department_id, code, name, active,
                                       created_at, updated_at, created_by, updated_by)
                VALUES (:id, :dept, :code, :name, :active, :now, :now, :actor, :actor)
                """)
                .param("id", id).param("dept", departmentId).param("code", code).param("name", code)
                .param("active", active).param("now", NOW).param("actor", SystemActors.SYSTEM)
                .update();
        return id;
    }

    private UUID insertEmployee(String number, String email, UUID deptId, UUID posId, UUID locId, boolean active) {
        UUID id = UuidV7.generate();
        jdbc.sql("""
                INSERT INTO employees (id, employee_number, first_name, last_name, email,
                                       department_id, position_id, location_id, active,
                                       created_at, updated_at, created_by, updated_by)
                VALUES (:id, :num, 'Ana', 'Perez', :email, :dept, :pos, :loc, :active, :now, :now, :actor, :actor)
                """)
                .param("id", id).param("num", number).param("email", email)
                .param("dept", deptId).param("pos", posId).param("loc", locId)
                .param("active", active).param("now", NOW).param("actor", SystemActors.SYSTEM)
                .update();
        return id;
    }

    private UUID insertUser(String email, UUID employeeId, boolean active) {
        UUID id = UuidV7.generate();
        jdbc.sql("""
                INSERT INTO users (id, employee_id, email, password_hash, active,
                                   created_at, updated_at, created_by, updated_by)
                VALUES (:id, :emp, :email, 'hash', :active, :now, :now, :actor, :actor)
                """)
                .param("id", id).param("emp", employeeId).param("email", email)
                .param("active", active).param("now", NOW).param("actor", SystemActors.SYSTEM)
                .update();
        return id;
    }

    private UUID insertRole(String code, boolean active) {
        UUID id = UuidV7.generate();
        jdbc.sql("""
                INSERT INTO roles (id, code, name, active, created_at, updated_at, created_by, updated_by)
                VALUES (:id, :code, :code, :active, :now, :now, :actor, :actor)
                """)
                .param("id", id).param("code", code).param("active", active)
                .param("now", NOW).param("actor", SystemActors.SYSTEM)
                .update();
        return id;
    }

    private void insertUserRole(UUID userId, UUID roleId, String scopeType, UUID scopeLocationId) {
        jdbc.sql("""
                INSERT INTO user_roles (id, user_id, role_id, scope_type, scope_location_id, created_at, created_by)
                VALUES (:id, :user, :role, :scope, :loc, :now, :actor)
                """)
                .param("id", UuidV7.generate()).param("user", userId).param("role", roleId)
                .param("scope", scopeType).param("loc", scopeLocationId)
                .param("now", NOW).param("actor", SystemActors.SYSTEM)
                .update();
    }

    private void insertToken(UUID userId, String tokenHash) {
        jdbc.sql("""
                INSERT INTO access_tokens (id, user_id, token_hash, expires_at, created_at)
                VALUES (:id, :user, :hash, :exp, :now)
                """)
                .param("id", UuidV7.generate()).param("user", userId)
                .param("hash", tokenHash).param("exp", NOW.plusHours(8)).param("now", NOW)
                .update();
    }
}
