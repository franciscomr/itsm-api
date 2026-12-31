package com.enterprise.itsm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.enterprise.itsm.shared.api.ApiResponse;
import com.enterprise.itsm.shared.api.Meta;
import com.enterprise.itsm.shared.api.TraceIdFilter;
import com.enterprise.itsm.shared.error.ApiException;
import com.enterprise.itsm.shared.error.ErrorCode;
import com.enterprise.itsm.shared.security.PublicEndpoint;
import com.enterprise.itsm.support.TestcontainersConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@Import({TestcontainersConfig.class, GlobalExceptionHandlerTest.ProbeConfig.class})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rejectsUnknownJsonPropertiesWith422() throws Exception {
        mockMvc.perform(post("/test/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"ok\",\"extraField\":123}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("extraField"))
                .andExpect(jsonPath("$.errors[0].detail").value("Propiedad desconocida: extraField"))
                .andExpect(jsonPath("$.meta.traceId").isNotEmpty());
    }

    @Test
    void rejectsUnknownJsonPropertiesInEnglishWhenRequested() throws Exception {
        mockMvc.perform(post("/test/probe")
                        .header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"ok\",\"extraField\":123}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value("Validation error"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].detail").value("Unknown property: extraField"));
    }

    @Test
    void handlesMalformedJsonValidationMethodNotAllowedNotFoundAndInternalError() throws Exception {
        mockMvc.perform(post("/test/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/test/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));

        mockMvc.perform(delete("/test/probe"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.errors[0].code").value("REQUEST_NOT_SUPPORTED"));

        mockMvc.perform(get("/test/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.errors[0].code").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(get("/test/probe/api-error"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_TRANSITION"));

        mockMvc.perform(get("/test/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.errors[0].code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.errors[0].detail").value("Intente más tarde o contacte a soporte indicando el traceId"));
    }

    @Test
    void wrapsSuccessfulResponseWithoutPaginationFields() throws Exception {
        mockMvc.perform(post("/test/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"ok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("ok"))
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.meta.traceId").isNotEmpty())
                .andExpect(jsonPath("$.meta.page").doesNotExist());
    }

    @TestConfiguration
    static class ProbeConfig {

        @RestController
        @RequestMapping("/test/probe")
        static class ProbeController {

            @PostMapping
            @PublicEndpoint
            ApiResponse<String> echo(@Valid @RequestBody ProbeRequest body, HttpServletRequest request) {
                return ApiResponse.of(body.name(), "ok", 200, Meta.of(TraceIdFilter.currentTraceId(request)));
            }

            @GetMapping("/api-error")
            @PublicEndpoint
            void apiError() {
                throw new ApiException(ErrorCode.INVALID_TRANSITION, "status", "error.invalid_transition");
            }

            @GetMapping("/boom")
            @PublicEndpoint
            void boom() {
                throw new IllegalStateException("secret internal detail");
            }
        }

        record ProbeRequest(@NotBlank String name) {
        }
    }
}
