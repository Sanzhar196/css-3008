package org.narxoz.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.HashMap;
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

@SpringBootTest(properties = "app.login.max-failures=5")
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class RegistrationTest {
    private static final String REGISTER = "/api/v1/auth/register";
    private static final String OPERATORS = "/api/v1/admin/operators";
    private static final String PASSWORD = "RegistrationTest-123!";
    private static final String ADMIN_ID = "p8-test-admin";
    private static final String ADMIN = "phase8-test-admin@example.test";
    private static final String ADMIN_PASSWORD = "Integration-test-admin-123!";
    private static final String CORRELATION = "posttrack-auth-test";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AccountUsers users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment environment;
    @Autowired @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlers;
    private final List<String> testEmails = new ArrayList<>();
    private final List<String> legacyIds = new ArrayList<>();

    @BeforeEach
    void adminFixture() {
        jdbc.update("""
                INSERT INTO posttrack_account (username, email, password_hash, role)
                VALUES (?, ?, ?, 'ADMIN')
                """, ADMIN_ID, ADMIN, encoder.encode(ADMIN_PASSWORD));
        legacyIds.add(ADMIN_ID);
    }

    @AfterEach
    void removeOnlyTestAccounts() {
        for (String email : testEmails) {
            jdbc.update("DELETE FROM posttrack_account WHERE email = ?", email);
        }
        for (String id : legacyIds) {
            jdbc.update("DELETE FROM posttrack_account WHERE username = ?", id);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "OPERATOR"})
    void registrationNormalizesContactDetailsAndIgnoresPrivilegedRoles(String requestedRole) throws Exception {
        assertFalse(environment.matchesProfiles("registration"));
        String username = username();
        accountRequest(REGISTER, username.toUpperCase(Locale.ROOT), PASSWORD, requestedRole)
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Correlation-Id", CORRELATION))
                .andExpect(jsonPath("$.email").value(username))
                .andExpect(jsonPath("$.role").value("CLIENT"))
                .andExpect(jsonPath("$.password").doesNotExist());

        var stored = jdbc.queryForMap(
                "SELECT role, password_hash, first_name, last_name, phone FROM posttrack_account WHERE email = ?", username);
        assertEquals("CLIENT", stored.get("role"));
        assertEquals("Аружан", stored.get("first_name"));
        assertEquals("Тестова", stored.get("last_name"));
        assertEquals("+77015550123", stored.get("phone"));
        String hash = (String) stored.get("password_hash");
        assertTrue(hash.startsWith("{bcrypt}") && encoder.matches(PASSWORD, hash));
        me(login(username.toUpperCase(Locale.ROOT), PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.email").value(username))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_CLIENT"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLIENT", "OPERATOR", "ADMIN"})
    void existingAccountKeepsItsIdentityRoleAndBcryptHashWhenEmailIsEnrolled(String role) throws Exception {
        String email = username();
        String originalId = "p8-legacy-" + UUID.randomUUID().toString().substring(0, 12);
        legacyIds.add(originalId);
        String originalPassword = "legacy-test";
        String hash = encoder.encode(originalPassword);
        jdbc.update("INSERT INTO posttrack_account (username, password_hash, role) VALUES (?, ?, ?)", originalId, hash, role);
        loginRequest(originalId, originalPassword).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE posttrack_account SET email = ? WHERE username = ? AND email IS NULL", email, originalId);
        me(login(email, originalPassword)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(originalId))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_" + role));
        assertEquals(hash, jdbc.queryForObject("SELECT password_hash FROM posttrack_account WHERE username = ?",
                String.class, originalId));
    }

    @Test
    void duplicateEmailCannotOverwriteExistingCredentialsOrRole() throws Exception {
        String username = username();
        accountRequest(REGISTER, username, PASSWORD, null).andExpect(status().isCreated());
        for (String taken : List.of(username.toUpperCase(Locale.ROOT), ADMIN)) {
            accountRequest(REGISTER, taken, "Different-password-456!", "ADMIN")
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
                "SELECT count(*) FROM posttrack_account WHERE email = ?", Integer.class, username));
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
        return Stream.of("", "Aa1!short", "no-uppercase123!", "NO-LOWERCASE123!", "MissingDigits!!!",
                "MissingSpecial123", "A1!" + "я".repeat(35));
    }

    @Test
    void passwordAtBcryptByteLimitCanSignIn() throws Exception {
        String username = username();
        String password = "Aa1!" + "я".repeat(34);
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
    void actuatorInfoRequiresAdminAndSensitiveEndpointsRemainUnexposed() throws Exception {
        String client = username();
        accountRequest(REGISTER, client, PASSWORD, null).andExpect(status().isCreated());
        String clientToken = login(client, PASSWORD);
        String adminToken = login(ADMIN, ADMIN_PASSWORD);

        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
        mvc.perform(withToken(get("/actuator/info"), clientToken)).andExpect(status().isForbidden());
        mvc.perform(withToken(get("/actuator/info"), adminToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.app.name").value("PostTrack"));
        for (String endpoint : List.of("env", "metrics", "heapdump")) {
            mvc.perform(withToken(get("/actuator/" + endpoint), adminToken)).andExpect(status().isNotFound());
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
        var created = mvc.perform(withToken(post(OPERATORS), adminToken).contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(operator, PASSWORD, "ADMIN")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("OPERATOR"))
                .andReturn().getResponse();
        String operatorId = JsonPath.read(created.getContentAsString(), "$.username");
        byte[] result = mvc.perform(withToken(get(OPERATORS), adminToken)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertTrue(List.of(json.readValue(result, AccountUsers.Account[].class))
                .contains(new AccountUsers.Account(operatorId, operator, "OPERATOR", true)));
        String operatorToken = login(operator, PASSWORD);
        me(operatorToken).andExpect(jsonPath("$.authorities[0]").value("ROLE_OPERATOR"));
        mvc.perform(withToken(get(OPERATORS), operatorToken)).andExpect(status().isForbidden());
        mvc.perform(withToken(patch(OPERATORS + "/" + ADMIN_ID), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isNotFound());

        setOperatorActive(adminToken, operatorId, false);
        me(operatorToken).andExpect(status().isUnauthorized());
        loginRequest(operator, PASSWORD).andExpect(status().isUnauthorized());
        setOperatorActive(adminToken, operatorId, true);
        me(operatorToken).andExpect(status().isUnauthorized());
        me(login(operator, PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void bootstrapDoesNotReplaceAnExistingAdministrator() throws Exception {
        users.bootstrapAdmin(ADMIN, "Another-bootstrap-secret-88!");
        login(ADMIN, ADMIN_PASSWORD);
        loginRequest(ADMIN, "Another-bootstrap-secret-88!").andExpect(status().isUnauthorized());
    }

    @Test
    void loginAndRegistrationAssetsArePublic() throws Exception {
        for (String asset : List.of("/", "/index.html", "/register.html", "/assets/app.css",
                "/assets/app.js", "/assets/registration.js", "/assets/router.js",
                "/assets/api-session.js", "/assets/ui.js", "/assets/parcel-status.js", "/assets/skyline.png")) {
            mvc.perform(get(asset)).andExpect(status().isOk());
        }
        mvc.perform(get("/assets/nonexistent.js")).andExpect(status().isNotFound());
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/")).andExpect(header().exists("Content-Security-Policy-Report-Only"))
                .andExpect(header().doesNotExist("Content-Security-Policy"));
    }

    @Test
    void invalidEmailIsRejected() throws Exception {
        accountRequest(REGISTER, "not-an-email", PASSWORD, null)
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

    private String credentials(String email, String password, String role) throws Exception {
        var data = new HashMap<>(Map.of("firstName", " Аружан ", "lastName", "Тестова",
                "email", email, "phone", "8 (701) 555-01-23", "password", password, "confirmPassword", password));
        if (role != null) data.put("role", role);
        return json.writeValueAsString(data);
    }

    @Test
    void rejectsNonKazakhstanPhoneAndMismatchedConfirmation() throws Exception {
        String email = username();
        String registration = credentials(email, PASSWORD, null);
        mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON)
                        .content(registration.replace("8 (701) 555-01-23", "+7 901 555 01 23")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("phone must be a Kazakhstan number"));
        var mismatch = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(registration);
        mismatch.put("confirmPassword", "Different123!");
        mvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(mismatch)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("password confirmation does not match"));
    }

    @Test
    void failedLoginLimitAppliesAcrossEmailsAndDoesNotTrustForwardedFor() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            rateLimitedLogin("missing" + attempt + "@example.test", null)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("invalid credentials"));
        }
        rateLimitedLogin(ADMIN, ADMIN_PASSWORD).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-Correlation-Id", CORRELATION));
        login(ADMIN, ADMIN_PASSWORD);
    }

    private ResultActions rateLimitedLogin(String email, String password) throws Exception {
        var request = post("/api/v1/auth/login").header("X-Correlation-Id", CORRELATION)
                .header("X-Forwarded-For", "198.51.100.5")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", email, "password", password == null ? "wrong" : password)));
        return mvc.perform(request.with(servlet -> {
            servlet.setRemoteAddr("198.51.100.32");
            return servlet;
        }));
    }

    private int registerTogether(CountDownLatch ready, String username) throws Exception {
        ready.countDown();
        if (!ready.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Both registration calls must be ready");
        }
        return accountRequest(REGISTER, username, PASSWORD, null).andReturn().getResponse().getStatus();
    }

    private ResultActions loginRequest(String username, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").header("X-Correlation-Id", CORRELATION)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", username, "password", password)))
                .with(request -> {
                    request.setRemoteAddr("192.0.2." + (10 + Math.floorMod(username.hashCode(), 200)));
                    return request;
                }));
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
        String email = "p8-" + UUID.randomUUID().toString().substring(0, 12) + "@example.test";
        testEmails.add(email);
        return email;
    }
}
