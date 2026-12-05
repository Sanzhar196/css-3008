package org.narxoz.parcel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.narxoz.config.Application;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = Application.class)
@AutoConfigureMockMvc
class ParcelManagementTest {
    private static final String PARCELS = "/api/v1/parcels";
    private static final String FACILITIES = "/api/v1/facilities";
    private static final String CORRELATION = "posttrack-parcel-test";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;

    private String key;
    private String client;
    private String otherClient;
    private String operator;
    private final List<UUID> facilities = new ArrayList<>();

    @BeforeEach
    void accounts() {
        key = UUID.randomUUID().toString().substring(0, 8);
        client = account("client", "CLIENT");
        otherClient = account("other", "CLIENT");
        operator = account("operator", "OPERATOR");
    }

    @AfterEach
    void removeTestRows() {
        jdbc.update("""
                DELETE FROM parcel_events WHERE parcel_id IN
                    (SELECT id FROM parcels WHERE client_username IN (?, ?))
                """, client, otherClient);
        jdbc.update("DELETE FROM parcels WHERE client_username IN (?, ?)", client, otherClient);
        facilities.forEach(id -> jdbc.update("DELETE FROM facilities WHERE id = ?", id));
        jdbc.update("DELETE FROM posttrack_account WHERE username IN (?, ?, ?)", client, otherClient, operator);
    }

    @Test
    void clientRegistersOwnParcelAndCannotInjectOperationalFields() throws Exception {
        JsonNode parcel = body(send(post(PARCELS), client, "CLIENT", Map.of(
                        "marketplace", "AliExpress", "externalTrackingNumber", "track-" + key,
                        "clientUsername", otherClient, "status", "DELIVERED", "weightKg", 4,
                        "currentFacilityId", UUID.randomUUID().toString()))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Correlation-Id", CORRELATION))
                .andExpect(jsonPath("$.clientUsername").value(client))
                .andExpect(jsonPath("$.status").value("REGISTERED")));
        assertTrue(parcel.get("trackingNumber").asText().matches("PT-[0-9A-F]{32}"));
        assertTrue(parcel.get("weightKg").isNull());
        assertTrue(parcel.get("currentFacilityId").isNull());
        UUID id = UUID.fromString(parcel.get("id").asText());

        var event = jdbc.queryForMap(
                "SELECT actor_username, from_status, to_status FROM parcel_events WHERE parcel_id = ?", id);
        assertEquals(client, event.get("actor_username"));
        assertNull(event.get("from_status"));
        assertEquals("REGISTERED", event.get("to_status"));
        mvc.perform(as(get(PARCELS + "/" + id), client, "CLIENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingNumber").value(parcel.get("trackingNumber").asText()));
    }

    @Test
    void operatorRegistersForExistingClientAndInternalNumbersAreUnique() throws Exception {
        var first = create(client, "a");
        var second = body(send(post(PARCELS + "/on-behalf"), operator, "OPERATOR", Map.of(
                        "clientUsername", client.toUpperCase(Locale.ROOT), "marketplace", "shop",
                        "externalTrackingNumber", external("b")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.clientUsername").value(client)));
        assertNotEquals(first.get("trackingNumber").asText(), second.get("trackingNumber").asText());
        assertEquals(operator, jdbc.queryForObject("SELECT actor_username FROM parcel_events WHERE parcel_id = ?",
                String.class, UUID.fromString(second.get("id").asText())));
        send(post(PARCELS + "/on-behalf"), operator, "OPERATOR", Map.of(
                        "clientUsername", operator, "marketplace", "shop", "externalTrackingNumber", external("bad")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void normalizedExternalNumberIsUniquePerMarketplaceAndFailureCreatesNoExtraEvent() throws Exception {
        create(client, "same");
        send(post(PARCELS), otherClient, "CLIENT", Map.of(
                        "marketplace", "SHOP ", "externalTrackingNumber", external("same").toLowerCase(Locale.ROOT)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE"));
        send(post(PARCELS), otherClient, "CLIENT", Map.of(
                        "marketplace", "other-shop", "externalTrackingNumber", external("same")))
                .andExpect(status().isCreated());
        assertEquals(2, jdbc.queryForObject("""
                SELECT count(*) FROM parcel_events e JOIN parcels p ON p.id = e.parcel_id
                WHERE p.client_username IN (?, ?)
                """, Integer.class, client, otherClient));
    }

    @Test
    void clientListDetailAndBothKindsOfTrackingSearchAreOwnerScoped() throws Exception {
        var mine = create(client, "mine");
        var other = create(otherClient, "other");
        mvc.perform(as(get(PARCELS), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(mine.get("id").asText()));
        mvc.perform(as(get(PARCELS + "/" + other.get("id").asText()), client, "CLIENT"))
                .andExpect(status().isNotFound());
        for (String tracking : List.of(other.get("trackingNumber").asText(), external("other"))) {
            mvc.perform(as(get(PARCELS).param("trackingNumber", tracking), client, "CLIENT"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        }
        mvc.perform(as(get(PARCELS).param("trackingNumber", external("mine").toLowerCase(Locale.ROOT)), client, "CLIENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(as(get(PARCELS).param("trackingNumber", external("other")), "admin-test", "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(other.get("id").asText()));
    }

    @Test
    void validatesInputAndRejectsUnauthorizedOperations() throws Exception {
        mvc.perform(get(PARCELS)).andExpect(status().isUnauthorized());
        for (String tracking : List.of("", "bad tracking", "x".repeat(65))) {
            send(post(PARCELS), client, "CLIENT", Map.of("marketplace", "Shop", "externalTrackingNumber", tracking))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION"));
        }
        send(post(PARCELS + "/on-behalf"), client, "CLIENT", Map.of())
                .andExpect(status().isForbidden());
        send(put(PARCELS + "/" + UUID.randomUUID() + "/details"), client, "CLIENT", Map.of("weightKg", 1))
                .andExpect(status().isForbidden());
        send(put(PARCELS + "/" + UUID.randomUUID() + "/details"), "admin-test", "ADMIN", Map.of())
                .andExpect(status().isForbidden());
        send(post(FACILITIES), operator, "OPERATOR", Map.of()).andExpect(status().isForbidden());
        mvc.perform(as(get(FACILITIES), client, "CLIENT")).andExpect(status().isForbidden());
    }

    @Test
    void operatorAssignsDetailsWithActiveFacilitiesAndPickupPointType() throws Exception {
        String id = create(client, "details").get("id").asText();
        UUID warehouse = facility("WH", "WAREHOUSE");
        UUID pickup = facility("PP", "PICKUP_POINT");
        var details = Map.of("productName", "Books", "weightKg", 1.125, "origin", "Origin",
                "destination", "Destination", "currentFacilityId", warehouse, "destinationPickupPointId", pickup);
        send(put(PARCELS + "/" + id + "/details"), operator, "OPERATOR", details)
                .andExpect(status().isOk()).andExpect(jsonPath("$.weightKg").value(1.125))
                .andExpect(jsonPath("$.status").value("REGISTERED"));
        send(put(PARCELS + "/" + id + "/details"), operator, "OPERATOR",
                Map.of("destinationPickupPointId", warehouse)).andExpect(status().isBadRequest());
        send(put(PARCELS + "/" + id + "/details"), operator, "OPERATOR",
                Map.of("currentFacilityId", UUID.randomUUID())).andExpect(status().isBadRequest());
        send(put(PARCELS + "/" + id + "/details"), operator, "OPERATOR",
                Map.of("weightKg", -1)).andExpect(status().isBadRequest());
        send(put(FACILITIES + "/" + pickup), "admin-test", "ADMIN",
                Map.of("name", "Pickup", "city", "City", "address", "Address", "active", false))
                .andExpect(status().isOk());
        send(put(PARCELS + "/" + id + "/details"), operator, "OPERATOR", details)
                .andExpect(status().isBadRequest());
        mvc.perform(as(get(PARCELS + "/" + id), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.destinationPickupPointId").value(pickup.toString()))
                .andExpect(jsonPath("$.productName").value("Books"));
    }

    @Test
    void outerRollbackRemovesParcelAndInitialEventTogether() {
        var id = new AtomicReference<UUID>();
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            try {
                id.set(UUID.fromString(create(client, "rollback").get("id").asText()));
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
            throw new IllegalStateException("rollback example");
        }));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM parcels WHERE id = ?", Integer.class, id.get()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM parcel_events WHERE parcel_id = ?", Integer.class, id.get()));
    }

    private JsonNode create(String owner, String suffix) throws Exception {
        return body(send(post(PARCELS), owner, "CLIENT",
                Map.of("marketplace", "shop", "externalTrackingNumber", external(suffix)))
                .andExpect(status().isCreated()));
    }

    private UUID facility(String prefix, String type) throws Exception {
        var response = body(send(post(FACILITIES), "admin-test", "ADMIN", Map.of(
                        "code", prefix + "-" + key, "type", type, "name", prefix, "city", "City", "address", "Address"))
                .andExpect(status().isCreated()));
        UUID id = UUID.fromString(response.get("id").asText());
        facilities.add(id);
        return id;
    }

    private String external(String suffix) {
        return "EXT-" + key + "-" + suffix;
    }

    private String account(String name, String role) {
        String username = "p3-" + name + "-" + key;
        jdbc.update("INSERT INTO posttrack_account (username, password_hash, role) VALUES (?, ?, ?)",
                username, "mock-jwt-fixture", role);
        return username;
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String actor, String role, Map<String, ?> data)
            throws Exception {
        return mvc.perform(as(request, actor, role).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(data)));
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String actor, String role) {
        return request.with(jwt().jwt(token -> token.subject(actor)).authorities(() -> "ROLE_" + role))
                .header("X-Correlation-Id", CORRELATION);
    }

    private JsonNode body(ResultActions response) throws Exception {
        return json.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }
}
