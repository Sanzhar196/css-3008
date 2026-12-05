package org.narxoz.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "POSTTRACK_ADMIN_USERNAME=phase2-test-admin",
        "POSTTRACK_ADMIN_PASSWORD=Integration-test-admin-only"
})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class RegistrationTest {
    private static final String REGISTER = "/api/v1/auth/register";
    private static final String OPERATORS = "/api/v1/admin/operators";
    private static final String PASSWORD = "RegistrationTest-123";
    private static final String ADMIN = "phase2-test-admin";
    private static final String ADMIN_PASSWORD = "Integration-test-admin-only";
    private static final String CORRELATION = "posttrack-auth-test";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AccountUsers users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment environment;
    @Autowired @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlers;
    private final List<String> testUsernames = new ArrayList<>();

    @AfterEach
    void removeOnlyTestAccounts() {
        for (String username : testUsernames) {
            jdbc.update("DELETE FROM posttrack_account WHERE username = ?", username);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "OPERATOR"})
    void registrationIgnoresRequestedStaffRoleAndPersistsClient(String requestedRole) throws Exception {
        assertFalse(environment.matchesProfiles("registration"));
        String username = username();
        accountRequest(REGISTER, username.toUpperCase(Locale.ROOT), PASSWORD, requestedRole)
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Correlation-Id", CORRELATION))
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.role").value("CLIENT"))
                .andExpect(jsonPath("$.password").doesNotExist());

        var stored = jdbc.queryForMap(
                "SELECT role, password_hash FROM posttrack_account WHERE username = ?", username);
        assertEquals("CLIENT", stored.get("role"));
        String hash = (String) stored.get("password_hash");
        assertTrue(hash.startsWith("{bcrypt}") && encoder.matches(PASSWORD, hash));
        me(login(username.toUpperCase(Locale.ROOT), PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_CLIENT"));
    }

    @Test
    void loginReadsAnAccountAlreadyStoredInPostgres() throws Exception {
        String username = username();
        jdbc.update("INSERT INTO posttrack_account (username, password_hash, role) VALUES (?, ?, 'CLIENT')",
                username, encoder.encode(PASSWORD));
        me(login(username, PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void duplicateUsernameCannotOverwriteExistingCredentialsOrRole() throws Exception {
        String username = username();
        accountRequest(REGISTER, username, PASSWORD, null).andExpect(status().isCreated());
        for (String taken : List.of(username.toUpperCase(Locale.ROOT), ADMIN)) {
            accountRequest(REGISTER, taken, "different-password", "ADMIN")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE"))
                    .andExpect(jsonPath("$.correlationId").value(CORRELATION));
        }
        login(username, PASSWORD);
        login(ADMIN, ADMIN_PASSWORD);
    }

    @Test
    void simultaneousRegistrationsAllowOneClient() throws Exception {
        String username = username();
        var ready = new CountDownLatch(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> registerTogether(ready, username));
            var second = executor.submit(() -> registerTogether(ready, username.toUpperCase(Locale.ROOT)));
            assertEquals(List.of(201, 409),
                    Stream.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)).sorted().toList());
        }
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM posttrack_account WHERE username = ?", Integer.class, username));
    }

    @ParameterizedTest
    @MethodSource("invalidPasswords")
    void invalidPasswordsAreRejected(String password) throws Exception {
        accountRequest(REGISTER, username(), password, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION));
    }

    static Stream<String> invalidPasswords() {
        return Stream.of("", "short", "😀".repeat(4), "я".repeat(37));
    }

    @Test
    void passwordAtBcryptByteLimitCanSignIn() throws Exception {
        String username = username();
        String password = "я".repeat(36);
        accountRequest(REGISTER, username, password, null).andExpect(status().isCreated());
        login(username, password);
    }

    @Test
    void wrongPasswordAndMissingTokenReturn401WithCorrelation() throws Exception {
        loginRequest(ADMIN, "wrong-password").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().string("X-Correlation-Id", CORRELATION))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION));
        mvc.perform(get(OPERATORS).header("X-Correlation-Id", CORRELATION))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.correlationId").value(CORRELATION));
    }

    @Test
    void clientsCannotProvisionStaff() throws Exception {
        String username = username();
        accountRequest(REGISTER, username, PASSWORD, null).andExpect(status().isCreated());
        String token = login(username, PASSWORD);
        for (String requested : List.of("OPERATOR", "ADMIN")) {
            mvc.perform(withToken(post(OPERATORS), token).contentType(MediaType.APPLICATION_JSON)
                            .content(credentials(username(), PASSWORD, requested)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.correlationId").value(CORRELATION));
        }
    }

    @Test
    void retiredRoutesAreAbsentFromMvcAndOpenApi() throws Exception {
        String retired = "/api/v1/purchase-requests";
        assertFalse(handlers.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternValues().stream()).anyMatch(path -> path.startsWith(retired)));

        byte[] result = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        var spec = json.readTree(result);
        var paths = spec.path("paths");
        assertTrue(paths.has("/api/v1/parcels/{id}/history"));
        assertTrue(paths.has("/api/v1/facilities"));
        assertFalse(paths.properties().stream().anyMatch(path -> path.getKey().startsWith(retired)));
        assertEquals("bearer", spec.at("/components/securitySchemes/bearerAuth/scheme").asText());
    }

    @Test
    void adminCanCreateListDisableAndReenableOperatorsWithoutRevivingOldTokens() throws Exception {
        String adminToken = login(ADMIN, ADMIN_PASSWORD);
        me(adminToken).andExpect(jsonPath("$.authorities[0]").value("ROLE_ADMIN"));
        String operator = username();
        mvc.perform(withToken(post(OPERATORS), adminToken).contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(operator, PASSWORD, "ADMIN")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("OPERATOR"));
        byte[] result = mvc.perform(withToken(get(OPERATORS), adminToken)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertTrue(List.of(json.readValue(result, AccountUsers.Account[].class))
                .contains(new AccountUsers.Account(operator, "OPERATOR", true)));
        String operatorToken = login(operator, PASSWORD);
        me(operatorToken).andExpect(jsonPath("$.authorities[0]").value("ROLE_OPERATOR"));
        mvc.perform(withToken(get(OPERATORS), operatorToken)).andExpect(status().isForbidden());
        mvc.perform(withToken(patch(OPERATORS + "/" + ADMIN), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isNotFound());

        setOperatorActive(adminToken, operator, false);
        me(operatorToken).andExpect(status().isUnauthorized());
        loginRequest(operator, PASSWORD).andExpect(status().isUnauthorized());
        setOperatorActive(adminToken, operator, true);
        me(operatorToken).andExpect(status().isUnauthorized());
        me(login(operator, PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void bootstrapDoesNotReplaceAnExistingAdministrator() throws Exception {
        users.bootstrapAdmin(ADMIN, "another-test-bootstrap-password");
        login(ADMIN, ADMIN_PASSWORD);
        loginRequest(ADMIN, "another-test-bootstrap-password").andExpect(status().isUnauthorized());
    }

    @Test
    void registrationPageAndScriptAreAvailableWithoutProfile() throws Exception {
        mvc.perform(get("/register.html")).andExpect(status().isOk());
        mvc.perform(get("/registration.js")).andExpect(status().isOk());
    }

    @Test
    void invalidUsernameIsRejected() throws Exception {
        accountRequest(REGISTER, "not a username", PASSWORD, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));
    }

    private void setOperatorActive(String adminToken, String username, boolean active) throws Exception {
        mvc.perform(withToken(patch(OPERATORS + "/" + username), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("active", active))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(active));
    }

    private ResultActions accountRequest(String path, String username, String password, String role) throws Exception {
        return mvc.perform(post(path).header("X-Correlation-Id", CORRELATION)
                .contentType(MediaType.APPLICATION_JSON).content(credentials(username, password, role)));
    }

    private String credentials(String username, String password, String role) throws Exception {
        return json.writeValueAsString(role == null
                ? Map.of("username", username, "password", password)
                : Map.of("username", username, "password", password, "role", role));
    }

    private int registerTogether(CountDownLatch ready, String username) throws Exception {
        ready.countDown();
        if (!ready.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Both registration calls must be ready");
        }
        return accountRequest(REGISTER, username, PASSWORD, null).andReturn().getResponse().getStatus();
    }

    private ResultActions loginRequest(String username, String password) throws Exception {
        return accountRequest("/api/v1/auth/login", username, password, null);
    }

    private String login(String username, String password) throws Exception {
        var response = loginRequest(username, password)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andReturn().getResponse();
        return JsonPath.read(response.getContentAsString(), "$.accessToken");
    }

    private ResultActions me(String token) throws Exception {
        return mvc.perform(withToken(get("/api/me"), token));
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-Correlation-Id", CORRELATION);
    }

    private String username() {
        String username = "phase2-" + UUID.randomUUID().toString().substring(0, 12);
        testUsernames.add(username);
        return username;
    }
}
