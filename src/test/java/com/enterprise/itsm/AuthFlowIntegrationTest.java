package com.enterprise.itsm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.enterprise.itsm.core.identity.application.AdvisoryLockKeys;
import com.enterprise.itsm.core.identity.application.SecurityCleanupJob;
import com.enterprise.itsm.core.identity.application.TokenService;
import com.enterprise.itsm.support.MutableClock;
import com.enterprise.itsm.support.TestcontainersConfig;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfig.class, AuthFlowIntegrationTest.ClockConfig.class})
class AuthFlowIntegrationTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-31T12:00:00Z");
    private static final UUID SYSTEM_ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String PASSWORD = "StrongPassword#2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private SecurityCleanupJob securityCleanupJob;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JsonMapper jsonMapper;

    private UUID adminRoleId;

    @BeforeEach
    void setUp() {
        clock.setInstant(BASE_TIME);
        jdbcClient.sql("DELETE FROM access_tokens").update();
        jdbcClient.sql("DELETE FROM login_attempts").update();
        jdbcClient.sql("DELETE FROM user_roles").update();
        jdbcClient.sql("DELETE FROM users").update();
        jdbcClient.sql("DELETE FROM employees").update();
        jdbcClient.sql("DELETE FROM positions").update();
        jdbcClient.sql("DELETE FROM departments").update();
        jdbcClient.sql("DELETE FROM locations").update();

        adminRoleId = jdbcClient.sql("SELECT id FROM roles WHERE code = 'ADMIN'")
                .query(UUID.class)
                .single();
    }

    @Test
    void loginStoresHashedTokenReturnsEnvelopeAndAuditsWithoutSecrets() throws Exception {
        UUID userId = createUser("admin@example.com", PASSWORD, null, true);
        assignRole(userId, adminRoleId, "GLOBAL");

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.0.0.10");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"  ADMIN@Example.COM \",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.meta.traceId").isNotEmpty())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.expiresAt").value(BASE_TIME.plus(Duration.ofHours(8)).toString()))
                .andExpect(jsonPath("$.data.user.id").value(userId.toString()))
                .andExpect(jsonPath("$.data.user.email").value("admin@example.com"))
                .andExpect(jsonPath("$.data.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.data.user.roles[0].roleCode").value("ADMIN"))
                .andExpect(jsonPath("$.data.user.roles[0].scopeType").value("GLOBAL"))
                .andReturn();

        JsonNode data = jsonMapper.readTree(result.getResponse().getContentAsString()).path("data");
        String rawToken = data.path("accessToken").asString();
        String expectedHash = tokenService.hashToken(rawToken);

        String storedHash = jdbcClient.sql("SELECT token_hash FROM access_tokens WHERE user_id = :userId")
                .param("userId", userId)
                .query(String.class)
                .single();
        assertThat(storedHash).isEqualTo(expectedHash).isNotEqualTo(rawToken);

        String auditRow = jdbcClient.sql("""
                        SELECT details::text
                        FROM audit_logs
                        WHERE action = 'auth.login' AND entity_id = :userId AND outcome = 'SUCCESS'
                        ORDER BY occurred_at DESC
                        LIMIT 1
                        """)
                .param("userId", userId)
                .query(String.class)
                .single();
        assertThat(auditRow).doesNotContain(PASSWORD).doesNotContain(rawToken);
    }

    @Test
    void loginValidatesEmailLengthAndPasswordUtf8ByteLengthWith422() throws Exception {
        String longEmail = "a".repeat(170) + "@example.com"; // 182 chars
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + longEmail + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("email"));

        String asciiTooLong = "a".repeat(73);
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"password\":\"" + asciiTooLong + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"));

        // 25 3-byte UTF-8 characters = 75 bytes (< 72 chars!)
        String multibyteTooLong = "€".repeat(25);
        assertThat(multibyteTooLong.length()).isLessThan(72);
        assertThat(multibyteTooLong.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(72);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"password\":\"" + multibyteTooLong + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"));
    }

    @Test
    void loginLockoutTableMatchesSpecWithControlledClock() throws Exception {
        String email = "lockout@example.com";
        String ip = "10.0.0.20";
        UUID userId = createUser(email, PASSWORD, null, true);
        assignRole(userId, adminRoleId, "GLOBAL");

        // Failure 1 -> no lock
        performLogin(email, "wrong-password-1", ip)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHENTICATED"));
        assertAttempt(email, ip, 1, null);

        // Failure 2 -> no lock
        performLogin(email, "wrong-password-2", ip)
                .andExpect(status().isUnauthorized());
        assertAttempt(email, ip, 2, null);

        // Failure 3 -> 2s lock
        performLogin(email, "wrong-password-3", ip)
                .andExpect(status().isUnauthorized());
        assertAttempt(email, ip, 3, BASE_TIME.plusSeconds(2));

        // During 2s lock -> 429, counter unchanged
        clock.advance(Duration.ofSeconds(1));
        performLogin(email.toUpperCase(), PASSWORD, ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errors[0].code").value("RATE_LIMIT_EXCEEDED"));
        assertAttempt(email, ip, 3, BASE_TIME.plusSeconds(2));

        // Different IP is unaffected
        String otherIpToken = loginAndExtractToken(email, PASSWORD, "10.0.0.99");
        assertThat(otherIpToken).isNotBlank();

        // At +2s -> failure 4 -> 4s lock
        clock.advance(Duration.ofSeconds(1));
        Instant t4 = clock.instant();
        performLogin(email, "wrong-password-4", ip)
                .andExpect(status().isUnauthorized());
        assertAttempt(email, ip, 4, t4.plusSeconds(4));

        // At +3s -> 429
        clock.advance(Duration.ofSeconds(3));
        performLogin(email, PASSWORD, ip).andExpect(status().isTooManyRequests());

        // At +4s -> failure 5 -> 8s lock
        clock.advance(Duration.ofSeconds(1));
        Instant t5 = clock.instant();
        performLogin(email, "wrong-password-5", ip)
                .andExpect(status().isUnauthorized());
        assertAttempt(email, ip, 5, t5.plusSeconds(8));

        // At +7s -> 429
        clock.advance(Duration.ofSeconds(7));
        performLogin(email, PASSWORD, ip).andExpect(status().isTooManyRequests());

        // At +8s -> failure 6 -> 15m lock
        clock.advance(Duration.ofSeconds(1));
        Instant t6 = clock.instant();
        performLogin(email, "wrong-password-6", ip)
                .andExpect(status().isUnauthorized());
        assertAttempt(email, ip, 6, t6.plus(Duration.ofMinutes(15)));

        // At +14m59s -> 429
        clock.advance(Duration.ofMinutes(15).minusSeconds(1));
        performLogin(email, PASSWORD, ip).andExpect(status().isTooManyRequests());

        // At +15m -> failure 7 -> 15m lock again
        clock.advance(Duration.ofSeconds(1));
        Instant t7 = clock.instant();
        performLogin(email, "wrong-password-7", ip)
                .andExpect(status().isUnauthorized());
        assertAttempt(email, ip, 7, t7.plus(Duration.ofMinutes(15)));

        // After wait expires -> valid login resets counter
        clock.advance(Duration.ofMinutes(15));
        performLogin(email, PASSWORD, ip).andExpect(status().isOk());
        Integer remaining = jdbcClient.sql(
                        "SELECT COUNT(*) FROM login_attempts WHERE email_normalized = :email AND client_ip = :ip")
                .param("email", email)
                .param("ip", ip)
                .query(Integer.class)
                .single();
        assertThat(remaining).isZero();

        // Next failure starts fresh at count=1 with no lock
        performLogin(email, "wrong-after-reset", ip).andExpect(status().isUnauthorized());
        assertAttempt(email, ip, 1, null);

        // Verify FAILURE and DENIED audit entries were committed despite 401/429
        Integer failureAudits = jdbcClient.sql("""
                        SELECT COUNT(*) FROM audit_logs
                        WHERE action = 'auth.login' AND outcome = 'FAILURE' AND client_ip = :ip
                        """)
                .param("ip", ip)
                .query(Integer.class)
                .single();
        Integer deniedAudits = jdbcClient.sql("""
                        SELECT COUNT(*) FROM audit_logs
                        WHERE action = 'auth.login' AND outcome = 'DENIED' AND client_ip = :ip
                        """)
                .param("ip", ip)
                .query(Integer.class)
                .single();
        assertThat(failureAudits).isEqualTo(8);
        assertThat(deniedAudits).isEqualTo(4);
    }

    @Test
    void invalidCredentialsGiveUniform401ForUnknownInactiveNoRoleAndInactiveEmployee() throws Exception {
        UUID inactiveUserId = createUser("inactive@example.com", PASSWORD, null, false);
        assignRole(inactiveUserId, adminRoleId, "GLOBAL");

        createUser("norole@example.com", PASSWORD, null, true);

        UUID inactiveEmpId = createEmployee("EMP-001", "inactive-emp@example.com", false);
        UUID userWithInactiveEmp = createUser("empuser@example.com", PASSWORD, inactiveEmpId, true);
        assignRole(userWithInactiveEmp, adminRoleId, "GLOBAL");

        String ip = "10.0.0.30";
        String unknownBody = performLogin("ghost@example.com", PASSWORD, ip)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String inactiveUserBody = performLogin("inactive@example.com", PASSWORD, ip)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String noRoleBody = performLogin("norole@example.com", PASSWORD, ip)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String inactiveEmpBody = performLogin("empuser@example.com", PASSWORD, ip)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        String expectedDetail = jsonMapper.readTree(unknownBody).path("errors").get(0).path("detail").asString();
        assertThat(jsonMapper.readTree(inactiveUserBody).path("errors").get(0).path("detail").asString())
                .isEqualTo(expectedDetail);
        assertThat(jsonMapper.readTree(noRoleBody).path("errors").get(0).path("detail").asString())
                .isEqualTo(expectedDetail);
        assertThat(jsonMapper.readTree(inactiveEmpBody).path("errors").get(0).path("detail").asString())
                .isEqualTo(expectedDetail);
    }

    @Test
    void parallelLoginAttemptsDoNotBypassAdvisoryLock() throws Exception {
        String email = "parallel@example.com";
        String ip = "10.0.0.40";
        UUID userId = createUser(email, PASSWORD, null, true);
        assignRole(userId, adminRoleId, "GLOBAL");

        // Deterministic proof: hold advisory xact lock in another DB connection
        long lockKey = AdvisoryLockKeys.loginAttempt(email, ip);
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement("SELECT pg_try_advisory_xact_lock(?)")) {
                ps.setLong(1, lockKey);
                ps.executeQuery();
            }
            performLogin(email, PASSWORD, ip)
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.errors[0].code").value("RATE_LIMIT_EXCEEDED"));
            conn.rollback();
        }

        // Real concurrent requests for the same (email, ip)
        int threads = 4;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return performLogin(email, "wrong-parallel", ip)
                            .andReturn().getResponse().getStatus();
                }));
            }
            ready.await();
            start.countDown();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
        }

        assertThat(statuses).allMatch(s -> s == 401 || s == 429);
        assertThat(statuses).contains(429);
        long count401 = statuses.stream().filter(s -> s == 401).count();
        Integer recordedFailures = jdbcClient.sql(
                        "SELECT COALESCE(MAX(failed_count), 0) FROM login_attempts WHERE email_normalized = :email AND client_ip = :ip")
                .param("email", email)
                .param("ip", ip)
                .query(Integer.class)
                .single();
        assertThat(recordedFailures).isEqualTo((int) count401);
    }

    @Test
    void meLogoutRevokeAllAndTokenValidityRules() throws Exception {
        UUID empId = createEmployee("EMP-100", "jane@example.com", true);
        UUID userId = createUser("jane@example.com", PASSWORD, empId, true);
        assignRole(userId, adminRoleId, "GLOBAL");

        UUID otherUserId = createUser("other@example.com", PASSWORD, null, true);
        assignRole(otherUserId, adminRoleId, "GLOBAL");

        String token1 = loginAndExtractToken("jane@example.com", PASSWORD, "10.0.0.50");
        String token2 = loginAndExtractToken("jane@example.com", PASSWORD, "10.0.0.51");
        String token3 = loginAndExtractToken("jane@example.com", PASSWORD, "10.0.0.52");
        String otherToken = loginAndExtractToken("other@example.com", PASSWORD, "10.0.0.53");

        // Unauthenticated / invalid token -> 401
        mockMvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/logout")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/revoke-all")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());

        // GET /me returns user, employee, and all 7 core permissions with GLOBAL scope
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.id").value(userId.toString()))
                .andExpect(jsonPath("$.data.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.data.employee.id").value(empId.toString()))
                .andExpect(jsonPath("$.data.employee.employeeNumber").value("EMP-100"))
                .andExpect(jsonPath("$.data.permissions.length()").value(7))
                .andExpect(jsonPath("$.data.permissions[0].scopes[0].scopeType").value("GLOBAL"));

        // Logout revokes only token1
        mockMvc.perform(post("/api/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token2))
                .andExpect(status().isOk());

        // Revoke-all revokes token2 and token3, leaving otherToken valid
        mockMvc.perform(post("/api/v1/auth/revoke-all").header(HttpHeaders.AUTHORIZATION, "Bearer " + token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token2))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token3))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isOk());

        // Expired token gives 401
        clock.advance(Duration.ofHours(8));
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isUnauthorized());

        // Deactivated employee invalidates active token immediately
        String empToken = loginAndExtractToken("jane@example.com", PASSWORD, "10.0.0.54");
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken))
                .andExpect(status().isOk());
        jdbcClient.sql("UPDATE employees SET active = FALSE WHERE id = :id").param("id", empId).update();
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken))
                .andExpect(status().isUnauthorized());

        // Deactivated user invalidates active token immediately
        String otherToken2 = loginAndExtractToken("other@example.com", PASSWORD, "10.0.0.55");
        jdbcClient.sql("UPDATE users SET active = FALSE WHERE id = :id").param("id", otherUserId).update();
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken2))
                .andExpect(status().isUnauthorized());

        // User without active role invalidates active token immediately
        UUID rolelessUserId = createUser("temp@example.com", PASSWORD, null, true);
        assignRole(rolelessUserId, adminRoleId, "GLOBAL");
        String rolelessToken = loginAndExtractToken("temp@example.com", PASSWORD, "10.0.0.56");
        jdbcClient.sql("DELETE FROM user_roles WHERE user_id = :id").param("id", rolelessUserId).update();
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + rolelessToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cleanupJobDeletesOnlyExpiredTokensAndStaleLoginAttempts() throws Exception {
        UUID userId = createUser("cleanup@example.com", PASSWORD, null, true);
        assignRole(userId, adminRoleId, "GLOBAL");

        // Token created at BASE_TIME expires at BASE_TIME + 8h
        String oldToken = loginAndExtractToken("cleanup@example.com", PASSWORD, "10.0.0.60");
        clock.advance(Duration.ofHours(2));
        String freshToken = loginAndExtractToken("cleanup@example.com", PASSWORD, "10.0.0.61");

        // Insert a stale attempt (25h old) and a recent attempt (23h old) relative to cleanup time
        clock.advance(Duration.ofHours(6)); // BASE_TIME + 8h -> oldToken expired, freshToken valid
        Instant cleanupNow = clock.instant();
        insertLoginAttempt("stale@example.com", "10.0.0.70", 2, cleanupNow.minus(Duration.ofHours(25)));
        insertLoginAttempt("recent@example.com", "10.0.0.71", 2, cleanupNow.minus(Duration.ofHours(23)));

        securityCleanupJob.cleanUp();

        String oldHash = tokenService.hashToken(oldToken);
        String freshHash = tokenService.hashToken(freshToken);
        assertThat(countTokenByHash(oldHash)).isZero();
        assertThat(countTokenByHash(freshHash)).isEqualTo(1);
        assertThat(countAttempt("stale@example.com", "10.0.0.70")).isZero();
        assertThat(countAttempt("recent@example.com", "10.0.0.71")).isEqualTo(1);
    }

    private org.springframework.test.web.servlet.ResultActions performLogin(String email, String password, String ip)
            throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .with(req -> {
                    req.setRemoteAddr(ip);
                    return req;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private String loginAndExtractToken(String email, String password, String ip) throws Exception {
        MvcResult result = performLogin(email, password, ip)
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
    }

    private void assertAttempt(String email, String ip, int expectedCount, Instant expectedLockedUntil) {
        var row = jdbcClient.sql("""
                        SELECT failed_count, locked_until
                        FROM login_attempts
                        WHERE email_normalized = :email AND client_ip = :ip
                        """)
                .param("email", email)
                .param("ip", ip)
                .query((rs, n) -> {
                    OffsetDateTime odt = rs.getObject("locked_until", OffsetDateTime.class);
                    return new Object[]{rs.getInt("failed_count"), odt == null ? null : odt.toInstant()};
                })
                .single();
        assertThat(row[0]).isEqualTo(expectedCount);
        assertThat(row[1]).isEqualTo(expectedLockedUntil);
    }

    private UUID createUser(String email, String rawPassword, UUID employeeId, boolean active) {
        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        jdbcClient.sql("""
                        INSERT INTO users (id, employee_id, email, password_hash, active,
                                           created_at, updated_at, created_by, updated_by)
                        VALUES (:id, :empId, :email, :hash, :active, :now, :now, :actor, :actor)
                        """)
                .param("id", id)
                .param("empId", employeeId)
                .param("email", email)
                .param("hash", passwordEncoder.encode(rawPassword))
                .param("active", active)
                .param("now", now)
                .param("actor", SYSTEM_ACTOR)
                .update();
        return id;
    }

    private void assignRole(UUID userId, UUID roleId, String scopeType) {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        jdbcClient.sql("""
                        INSERT INTO user_roles (id, user_id, role_id, scope_type, scope_location_id, created_at, created_by)
                        VALUES (:id, :userId, :roleId, :scopeType, NULL, :now, :actor)
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("roleId", roleId)
                .param("scopeType", scopeType)
                .param("now", now)
                .param("actor", SYSTEM_ACTOR)
                .update();
    }

    private UUID createEmployee(String number, String email, boolean active) {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        UUID locId = UUID.randomUUID();
        UUID deptId = UUID.randomUUID();
        UUID posId = UUID.randomUUID();
        UUID empId = UUID.randomUUID();

        jdbcClient.sql("""
                        INSERT INTO locations (id, code, name, location_type, is_stockroom, active,
                                               created_at, updated_at, created_by, updated_by)
                        VALUES (:id, :code, 'HQ', 'SITE', FALSE, TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", locId)
                .param("code", "LOC-" + number)
                .param("now", now)
                .param("actor", SYSTEM_ACTOR)
                .update();
        jdbcClient.sql("""
                        INSERT INTO departments (id, code, name, active,
                                                 created_at, updated_at, created_by, updated_by)
                        VALUES (:id, :code, 'IT', TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", deptId)
                .param("code", "DEPT-" + number)
                .param("now", now)
                .param("actor", SYSTEM_ACTOR)
                .update();
        jdbcClient.sql("""
                        INSERT INTO positions (id, department_id, code, name, active,
                                               created_at, updated_at, created_by, updated_by)
                        VALUES (:id, :deptId, :code, 'Engineer', TRUE, :now, :now, :actor, :actor)
                        """)
                .param("id", posId)
                .param("deptId", deptId)
                .param("code", "POS-" + number)
                .param("now", now)
                .param("actor", SYSTEM_ACTOR)
                .update();
        jdbcClient.sql("""
                        INSERT INTO employees (id, employee_number, first_name, last_name, email,
                                               department_id, position_id, location_id, active,
                                               created_at, updated_at, created_by, updated_by)
                        VALUES (:id, :number, 'Jane', 'Doe', :email, :deptId, :posId, :locId, :active,
                                :now, :now, :actor, :actor)
                        """)
                .param("id", empId)
                .param("number", number)
                .param("email", email)
                .param("deptId", deptId)
                .param("posId", posId)
                .param("locId", locId)
                .param("active", active)
                .param("now", now)
                .param("actor", SYSTEM_ACTOR)
                .update();
        return empId;
    }

    private void insertLoginAttempt(String email, String ip, int count, Instant lastFailedAt) {
        jdbcClient.sql("""
                        INSERT INTO login_attempts (email_normalized, client_ip, failed_count, last_failed_at, locked_until)
                        VALUES (:email, :ip, :count, :lastFailedAt, NULL)
                        """)
                .param("email", email)
                .param("ip", ip)
                .param("count", count)
                .param("lastFailedAt", OffsetDateTime.ofInstant(lastFailedAt, ZoneOffset.UTC))
                .update();
    }

    private int countTokenByHash(String tokenHash) {
        return jdbcClient.sql("SELECT COUNT(*) FROM access_tokens WHERE token_hash = :hash")
                .param("hash", tokenHash)
                .query(Integer.class)
                .single();
    }

    private int countAttempt(String email, String ip) {
        return jdbcClient.sql(
                        "SELECT COUNT(*) FROM login_attempts WHERE email_normalized = :email AND client_ip = :ip")
                .param("email", email)
                .param("ip", ip)
                .query(Integer.class)
                .single();
    }

    @TestConfiguration
    static class ClockConfig {

        @Bean
        @Primary
        MutableClock mutableClock() {
            return MutableClock.utc(BASE_TIME);
        }
    }
}
