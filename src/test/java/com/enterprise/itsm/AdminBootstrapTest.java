package com.enterprise.itsm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.enterprise.itsm.core.identity.application.AdminBootstrapService;
import com.enterprise.itsm.support.TestcontainersConfig;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
@Import(TestcontainersConfig.class)
class AdminBootstrapTest {

    private static final UUID SYSTEM_ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private AdminBootstrapService adminBootstrapService;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM access_tokens").update();
        jdbcClient.sql("DELETE FROM user_roles").update();
        jdbcClient.sql("DELETE FROM users").update();
        jdbcClient.sql("DELETE FROM employees").update();
        jdbcClient.sql("DELETE FROM positions").update();
        jdbcClient.sql("DELETE FROM departments").update();
        jdbcClient.sql("DELETE FROM locations").update();
    }

    @Test
    void runningBootstrapTwiceDoesNotDuplicateAdminOrRole() {
        adminBootstrapService.bootstrapIfNeeded("Admin@Example.com", "BootstrapPass#2026");
        adminBootstrapService.bootstrapIfNeeded("admin@example.com", "BootstrapPass#2026");
        adminBootstrapService.bootstrapIfNeeded("second-admin@example.com", "AnotherPass#2026");

        Integer userCount = jdbcClient.sql("SELECT COUNT(*) FROM users")
                .query(Integer.class)
                .single();
        Integer roleCount = jdbcClient.sql("SELECT COUNT(*) FROM user_roles")
                .query(Integer.class)
                .single();
        assertThat(userCount).isEqualTo(1);
        assertThat(roleCount).isEqualTo(1);
    }

    @Test
    void bootstrapReusesExistingActiveUserWithoutOverwritingPassword() {
        UUID existingUserId = UUID.randomUUID();
        String originalHash = passwordEncoder.encode("OriginalPassword#1");
        OffsetDateTime now = OffsetDateTime.ofInstant(Instant.parse("2026-12-31T12:00:00Z"), ZoneOffset.UTC);

        jdbcClient.sql("""
                        INSERT INTO users (id, employee_id, email, password_hash, active,
                                           created_at, updated_at, created_by, updated_by)
                        VALUES (:id, NULL, 'existing@example.com', :hash, TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", existingUserId)
                .param("hash", originalHash)
                .param("now", now)
                .param("actor", SYSTEM_ACTOR)
                .update();

        adminBootstrapService.bootstrapIfNeeded("existing@example.com", "DifferentPassword#2");

        String storedHash = jdbcClient.sql("SELECT password_hash FROM users WHERE id = :id")
                .param("id", existingUserId)
                .query(String.class)
                .single();
        assertThat(storedHash).isEqualTo(originalHash);

        Integer adminRoleAssigned = jdbcClient.sql("""
                        SELECT COUNT(*)
                        FROM user_roles ur
                        JOIN roles r ON r.id = ur.role_id
                        WHERE ur.user_id = :userId AND r.code = 'ADMIN' AND ur.scope_type = 'GLOBAL'
                        """)
                .param("userId", existingUserId)
                .query(Integer.class)
                .single();
        assertThat(adminRoleAssigned).isEqualTo(1);
    }

    @Test
    void bootstrapFailsWhenExistingUserHasInactiveEmployee() {
        OffsetDateTime now = OffsetDateTime.ofInstant(Instant.parse("2026-12-31T12:00:00Z"), ZoneOffset.UTC);
        UUID locId = UUID.randomUUID();
        UUID deptId = UUID.randomUUID();
        UUID posId = UUID.randomUUID();
        UUID empId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        jdbcClient.sql("""
                        INSERT INTO locations (id, code, name, location_type, is_stockroom, active,
                                               created_at, updated_at, created_by, updated_by)
                        VALUES (:id, 'LOC-B', 'HQ', 'SITE', FALSE, TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", locId).param("now", now).param("actor", SYSTEM_ACTOR).update();
        jdbcClient.sql("""
                        INSERT INTO departments (id, code, name, active,
                                                 created_at, updated_at, created_by, updated_by)
                        VALUES (:id, 'DEPT-B', 'IT', TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", deptId).param("now", now).param("actor", SYSTEM_ACTOR).update();
        jdbcClient.sql("""
                        INSERT INTO positions (id, department_id, code, name, active,
                                               created_at, updated_at, created_by, updated_by)
                        VALUES (:id, :deptId, 'POS-B', 'Admin', TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", posId).param("deptId", deptId).param("now", now).param("actor", SYSTEM_ACTOR).update();
        jdbcClient.sql("""
                        INSERT INTO employees (id, employee_number, first_name, last_name, email,
                                               department_id, position_id, location_id, active,
                                               created_at, updated_at, created_by, updated_by)
                        VALUES (:id, 'EMP-B', 'Old', 'Admin', 'old@example.com', :deptId, :posId, :locId, FALSE,
                                :now, :now, :actor, :actor)
                        """)
                .param("id", empId).param("deptId", deptId).param("posId", posId).param("locId", locId)
                .param("now", now).param("actor", SYSTEM_ACTOR).update();
        jdbcClient.sql("""
                        INSERT INTO users (id, employee_id, email, password_hash, active,
                                           created_at, updated_at, created_by, updated_by)
                        VALUES (:id, :empId, 'old@example.com', :hash, TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", userId).param("empId", empId)
                .param("hash", passwordEncoder.encode("ExistingPass#2026"))
                .param("now", now).param("actor", SYSTEM_ACTOR).update();

        assertThatThrownBy(() -> adminBootstrapService.bootstrapIfNeeded("old@example.com", "NewPass#2026"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inactive employee");
    }

    @Test
    void bootstrapIsNoOpWhenEnvVarsAreBlankAndRejectsShortPassword() {
        adminBootstrapService.bootstrapIfNeeded(null, null);
        adminBootstrapService.bootstrapIfNeeded("", "BootstrapPass#2026");
        adminBootstrapService.bootstrapIfNeeded("admin@example.com", "   ");

        Integer userCount = jdbcClient.sql("SELECT COUNT(*) FROM users")
                .query(Integer.class)
                .single();
        assertThat(userCount).isZero();

        assertThatThrownBy(() -> adminBootstrapService.bootstrapIfNeeded("admin@example.com", "short"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("12");
    }
}
