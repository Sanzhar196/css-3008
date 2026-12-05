package org.narxoz.handler;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.narxoz.config.AccountUsers;
import org.narxoz.config.SecurityConfig;
import org.narxoz.parcel.ParcelController;
import org.narxoz.parcel.ParcelService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.autoconfigure.endpoint.EndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.endpoint.web.WebEndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.health.HealthEndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementContextAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({ParcelController.class, MeController.class})
@ImportAutoConfiguration({
        EndpointAutoConfiguration.class,
        HealthEndpointAutoConfiguration.class,
        WebEndpointAutoConfiguration.class,
        ManagementContextAutoConfiguration.class
})
@ContextConfiguration(classes = {ParcelController.class, MeController.class, ApiErrors.class, SecurityConfig.class, ApiSecurityHandlers.class})
@Import(CorrelationFilter.class)
class ApiSecurityTest {

    private static final String BASE = "/api/v1/parcels";
    private static final String CORRELATION_HEADER = "X-Correlation-Id";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ParcelService parcels;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @MockitoBean
    AccountUsers users;

    @Test
    void correlationHeaderComesBackOnA400() throws Exception {
        mvc.perform(post(BASE)
                        .header(CORRELATION_HEADER, "parcel-400")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"marketplace\":\"Market\",\"externalTrackingNumber\":\"\"}")
                        .with(jwt().authorities(() -> "ROLE_CLIENT")))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(CORRELATION_HEADER, "parcel-400"))
                .andExpect(jsonPath("$.correlationId").value("parcel-400"));
    }

    @ParameterizedTest
    @MethodSource("invalidCorrelationIds")
    void replacesInvalidCorrelationIdInHeaderAndBody(String invalidId) throws Exception {
        var response = mvc.perform(get(BASE + "/invalid-id")
                        .header(CORRELATION_HEADER, invalidId)
                        .with(jwt().authorities(() -> "ROLE_OPERATOR")))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse();

        String generated = response.getHeader(CORRELATION_HEADER);
        assertNotNull(generated);
        assertEquals(UUID.fromString(generated).toString(), generated);
        assertNotEquals(invalidId, generated);
        assertEquals(generated, JsonPath.<String>read(response.getContentAsString(), "$.correlationId"));
    }

    private static Stream<String> invalidCorrelationIds() {
        return Stream.of("", "contains space", "x".repeat(65));
    }

    @Test
    void actuatorHealthIsOpenWithoutToken() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void anonymousUnknownApiRouteIs401() throws Exception {
        mvc.perform(get("/api/v1/unknown"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        verifyNoInteractions(parcels);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_OPERATOR", "ROLE_ADMIN"})
    void authenticatedUnknownApiRouteIs403(String role) throws Exception {
        mvc.perform(get("/api/v1/unknown")
                        .with(jwt().authorities(() -> role))
                        .header("X-Correlation-Id", "unknown-route"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("not allowed for your role"))
                .andExpect(jsonPath("$.correlationId").value("unknown-route"));
        verifyNoInteractions(parcels);
    }

    @Test
    void anonymousCreateIs401WithoutCallingService() throws Exception {
        mvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"marketplace\":\"Market\",\"externalTrackingNumber\":\"EXT-123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        verifyNoInteractions(parcels);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATCH", "DELETE", "OPTIONS"})
    void unsupportedResourceMethodIs403(String method) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), BASE)
                        .with(jwt().authorities(() -> "ROLE_ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(parcels);
    }

    @Test
    void anonymousReadIs401WithErrorRecord() throws Exception {
        var response = mvc.perform(get(BASE + "/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("valid token required"))
                .andReturn().getResponse();
        String generated = response.getHeader(CORRELATION_HEADER);
        assertNotNull(generated);
        assertEquals(UUID.fromString(generated).toString(), generated);
        assertEquals(generated, JsonPath.<String>read(response.getContentAsString(), "$.correlationId"));
        verifyNoInteractions(parcels);
    }

    @Test
    void meReturnsUsernameAndAuthoritiesFromJwt() throws Exception {
        mvc.perform(get("/api/me").with(jwt().jwt(token -> token.subject("operator"))
                        .authorities(() -> "ROLE_OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("operator"))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_OPERATOR"));
    }

}
