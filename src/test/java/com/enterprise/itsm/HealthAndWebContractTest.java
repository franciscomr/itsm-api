package com.enterprise.itsm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.enterprise.itsm.shared.config.ItsmProperties;
import com.enterprise.itsm.support.TestcontainersConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class HealthAndWebContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ItsmProperties properties;

    @Autowired
    private Clock clock;

    @Test
    void healthEndpointIsPublicAndUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void defaultConfigurationAndClockAreLoaded() {
        assertThat(properties.timeZone()).isEqualTo(ZoneId.of("America/Mexico_City"));
        assertThat(properties.security().tokenTtl()).isEqualTo(Duration.ofHours(8));
        assertThat(properties.security().loginLockDuration()).isEqualTo(Duration.ofMinutes(15));
        assertThat(properties.security().cleanupCron()).isEqualTo("0 0 3 * * *");
        assertThat(clock.instant().getNano() % 1_000).isZero();
    }

    @Test
    void protectedEndpointReturns401EnvelopeInSpanishByDefaultAndEnglishOnAcceptLanguage() throws Exception {
        mockMvc.perform(get("/api/v1/protected"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Autenticación requerida o credenciales no válidas"))
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.meta.traceId").isNotEmpty());

        mockMvc.perform(get("/api/v1/protected").header("Accept-Language", "en"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required or invalid credentials"))
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.meta.traceId").isNotEmpty());
    }
}
