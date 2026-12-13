package org.narxoz.parcel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.narxoz.config.Application;
import org.narxoz.notification.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
    private static final String PERSONAL_ADDRESS = "/api/v1/me/warehouse-address";
    private static final String CLIENT_LOOKUP = "/api/v1/clients/by-code/";
    private static final String NOTIFICATIONS = "/api/v1/notifications";
    private static final String TARIFFS = "/api/v1/delivery-tariffs";
    private static final Map<String, String> DELIVERY_ROUTE = Map.of("originCountry", "IS", "destinationCountry", "NZ");
    private static final String CORRELATION = "posttrack-parcel-test";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;
    @Autowired NotificationService notifications;

    private String key;
    private String client;
    private String otherClient;
    private String operator;
    private final List<UUID> facilities = new ArrayList<>();
    private final List<UUID> tariffs = new ArrayList<>();

    @BeforeEach
    void accounts() {
        key = UUID.randomUUID().toString().substring(0, 8);
        client = account("client", "CLIENT");
        otherClient = account("other", "CLIENT");
        operator = account("operator", "OPERATOR");
    }

    @AfterEach
    void removeTestRows() {
        jdbc.update("DELETE FROM notifications WHERE recipient_account_id IN (?, ?)", client, otherClient);
        jdbc.update("""
                DELETE FROM parcel_events WHERE parcel_id IN
                    (SELECT id FROM parcels WHERE client_username IN (?, ?))
                """, client, otherClient);
        jdbc.update("DELETE FROM parcels WHERE client_username IN (?, ?)", client, otherClient);
        tariffs.forEach(id -> jdbc.update("DELETE FROM delivery_tariffs WHERE id = ?", id));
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
        mvc.perform(as(get(NOTIFICATIONS), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].type").value("PARCEL_REGISTERED"))
                .andExpect(jsonPath("$.items[0].messageKey").value("parcel.registered"))
                .andExpect(jsonPath("$.items[0].parcelId").value(id.toString()))
                .andExpect(jsonPath("$.items[0].messageParams.trackingNumber").value(parcel.get("trackingNumber").asText()))
                .andExpect(jsonPath("$.items[0].recipientAccountId").doesNotExist());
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
        assertEquals(2, notificationCount(client));
        assertEquals(0, notificationCount(operator));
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
        assertEquals(1, notificationCount(client));
        assertEquals(1, notificationCount(otherClient));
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
    void protectedParcelRoutesDistinguishAuthenticationRoleAndOwnership() throws Exception {
        var parcel = create(client, "protected-route");
        String path = PARCELS + "/" + parcel.get("id").asText();
        String missing = PARCELS + "/" + UUID.randomUUID();
        for (String suffix : List.of("", "/history", "/label/qr", "/label/barcode")) {
            mvc.perform(get(path + suffix).header("X-Correlation-Id", CORRELATION))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("X-Correlation-Id", CORRELATION))
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                    .andExpect(jsonPath("$.correlationId").value(CORRELATION));
            JsonNode forbiddenParcel = body(mvc.perform(as(get(path + suffix), otherClient, "CLIENT"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.correlationId").value(CORRELATION)));
            JsonNode nonexistentParcel = body(mvc.perform(as(get(missing + suffix), otherClient, "CLIENT"))
                    .andExpect(status().isNotFound()));
            assertEquals(nonexistentParcel, forbiddenParcel);
            mvc.perform(as(get(path + suffix), client, "CLIENT")).andExpect(status().isOk());
        }
        mvc.perform(get(path).header("Authorization", "Bearer invalid-token"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mvc.perform(as(get(PARCELS + "/lookup").param("trackingNumber", parcel.get("trackingNumber").asText()),
                        otherClient, "CLIENT")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        for (String actor : List.of(client, otherClient)) {
            send(put(path + "/status"), actor, "CLIENT", Map.of("status", "CANCELLED"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string("X-Correlation-Id", CORRELATION))
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.correlationId").value(CORRELATION));
        }
        mvc.perform(as(get(path), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REGISTERED"));
        assertEquals(1, countEvents(parcel.get("id").asText()));
    }

    @Test
    void pagesStatusSearchAndSummaryRespectParcelOwnership() throws Exception {
        var oldest = create(client, "page-oldest");
        var cancelled = create(client, "page-cancelled");
        var newest = create(client, "page-newest");
        var foreign = create(otherClient, "page-foreign");
        update(cancelled.get("id").asText(), "CANCELLED", null, null).andExpect(status().isOk());

        var pageRequest = get(PARCELS).param("size", "1").param("status", "REGISTERED");
        mvc.perform(as(pageRequest.param("page", "0"), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next-Page", "true"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(newest.get("id").asText()));
        mvc.perform(as(get(PARCELS).param("size", "1").param("status", "REGISTERED").param("page", "1"),
                        client, "CLIENT")).andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next-Page", "false"))
                .andExpect(jsonPath("$[0].id").value(oldest.get("id").asText()));
        mvc.perform(as(get(PARCELS).param("size", "1").param("status", "REGISTERED").param("page", "2"),
                        client, "CLIENT")).andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next-Page", "false"))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(as(get(PARCELS).param("status", "CANCELLED").param("trackingNumber", external("page-cancelled")),
                        client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(cancelled.get("id").asText()));
        mvc.perform(as(get(PARCELS).param("status", "REGISTERED").param("trackingNumber", external("page-cancelled")),
                        client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        for (String tracking : List.of(foreign.get("trackingNumber").asText(), external("page-foreign"))) {
            mvc.perform(as(get(PARCELS).param("size", "1").param("status", "REGISTERED")
                            .param("trackingNumber", tracking), client, "CLIENT")).andExpect(status().isOk())
                    .andExpect(header().string("X-Has-Next-Page", "false"))
                    .andExpect(jsonPath("$").isEmpty());
        }
        for (String role : List.of("OPERATOR", "ADMIN")) {
            String actor = role.equals("OPERATOR") ? operator : "admin-test";
            mvc.perform(as(get(PARCELS).param("status", "REGISTERED").param("trackingNumber", external("page-foreign")),
                            actor, role)).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].id").value(foreign.get("id").asText()));
        }

        mvc.perform(as(get(PARCELS + "/summary"), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.active").value(2))
                .andExpect(jsonPath("$.delivered").value(0));
        mvc.perform(as(get(PARCELS + "/summary"), otherClient, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.active").value(1));
        mvc.perform(get(PARCELS + "/summary")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidParcelPageSizeAndStatus() throws Exception {
        for (var params : List.of(Map.of("page", "-1"), Map.of("size", "0"), Map.of("size", "101"),
                Map.of("page", "2147483647", "size", "2"), Map.of("status", "UNKNOWN"))) {
            var query = get(PARCELS);
            params.forEach(query::param);
            mvc.perform(as(query, client, "CLIENT")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION"));
        }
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
                assertEquals(1, notificationCount(client));
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
            throw new IllegalStateException("rollback example");
        }));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM parcels WHERE id = ?", Integer.class, id.get()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM parcel_events WHERE parcel_id = ?", Integer.class, id.get()));
        assertEquals(0, notificationCount(client));
    }

    @Test
    void operatorDeliversParcelAndHistoryPreservesTimesLocationsAndActors() throws Exception {
        String id = create(client, "delivery").get("id").asText();
        UUID warehouse = facility("WH", "WAREHOUSE");
        UUID pickup = facility("PP", "PICKUP_POINT");
        send(put(PARCELS + "/" + id + "/details"), operator, "OPERATOR",
                Map.of("destinationPickupPointId", pickup)).andExpect(status().isOk());
        mvc.perform(as(get(PARCELS + "/" + id + "/transitions"), operator, "OPERATOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value("AT_WAREHOUSE"))
                .andExpect(jsonPath("$[1]").value("CANCELLED"));

        update(id, "AT_WAREHOUSE", warehouse, null).andExpect(status().isOk());
        update(id, "IN_TRANSIT", null, null).andExpect(status().isOk());
        update(id, "CUSTOMS", null, null).andExpect(status().isOk());
        update(id, "AT_DESTINATION", pickup, null).andExpect(status().isOk());
        update(id, "READY_FOR_PICKUP", null, null).andExpect(status().isOk());
        update(id, "DELIVERED", null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.currentFacilityId").value(pickup.toString()));
        assertClosedDetailsCannotChange(id);
        mvc.perform(as(get(PARCELS + "/summary"), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.active").value(0))
                .andExpect(jsonPath("$.delivered").value(1));

        send(put(FACILITIES + "/" + warehouse), "admin-test", "ADMIN",
                Map.of("name", "Renamed", "city", "Elsewhere", "address", "New address", "active", true))
                .andExpect(status().isOk());
        JsonNode events = body(mvc.perform(as(get(PARCELS + "/" + id + "/history"), "admin-test", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].facilityLocation").value(
                        org.hamcrest.Matchers.containsString("WH · City, Address")))
                .andExpect(jsonPath("$[1].actorUsername").value(operator)));
        mvc.perform(as(get(NOTIFICATIONS), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(7))
                .andExpect(jsonPath("$.items[0].type").value("PARCEL_DELIVERED"))
                .andExpect(jsonPath("$.items[1].type").value("PARCEL_READY_FOR_PICKUP"))
                .andExpect(jsonPath("$.items[2].type").value("PARCEL_STATUS_CHANGED"))
                .andExpect(jsonPath("$.items[2].messageParams.status").value("AT_DESTINATION"))
                .andExpect(jsonPath("$.items[6].type").value("PARCEL_REGISTERED"));
        List<String> expected = List.of("REGISTERED", "AT_WAREHOUSE", "IN_TRANSIT", "CUSTOMS",
                "AT_DESTINATION", "READY_FOR_PICKUP", "DELIVERED");
        assertEquals(expected.size(), events.size());
        for (int index = 0; index < expected.size(); index++) {
            assertEquals(expected.get(index), events.get(index).get("toStatus").asText());
            if (index > 0) {
                assertEquals(expected.get(index - 1), events.get(index).get("fromStatus").asText());
                assertTrue(Instant.parse(events.get(index - 1).get("occurredAt").asText())
                        .isBefore(Instant.parse(events.get(index).get("occurredAt").asText())));
            }
        }
        mvc.perform(as(get(PARCELS + "/" + id + "/transitions"), operator, "OPERATOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void operatorCannotEditCancelledParcelDetails() throws Exception {
        String id = create(client, "cancelled-details").get("id").asText();
        update(id, "CANCELLED", null, null).andExpect(status().isOk());

        assertClosedDetailsCannotChange(id);
        assertEquals(2, countEvents(id));
    }

    private void assertClosedDetailsCannotChange(String id) throws Exception {
        String path = PARCELS + "/" + id;
        JsonNode before = body(mvc.perform(as(get(path), client, "CLIENT")).andExpect(status().isOk()));

        send(put(path + "/details"), operator, "OPERATOR", Map.of("weightKg", 3, "productName", "Edited"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION));

        assertEquals(before, body(mvc.perform(as(get(path), client, "CLIENT")).andExpect(status().isOk())));
    }

    @Test
    void deniesInvalidTransitionsAndFacilitiesWithoutRecordingEvents() throws Exception {
        String id = create(client, "invalid-status").get("id").asText();
        UUID pickup = facility("PP", "PICKUP_POINT");
        UUID warehouse = facility("WH", "WAREHOUSE");
        update(id, "DELIVERED", null, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION));
        update(id, "AT_WAREHOUSE", null, null).andExpect(status().isBadRequest());
        update(id, "AT_WAREHOUSE", pickup, null).andExpect(status().isBadRequest());
        update(id, "AT_WAREHOUSE", UUID.randomUUID(), null).andExpect(status().isBadRequest());
        send(put(FACILITIES + "/" + warehouse), "admin-test", "ADMIN",
                Map.of("name", "Warehouse", "city", "City", "address", "Address", "active", false))
                .andExpect(status().isOk());
        update(id, "AT_WAREHOUSE", warehouse, null).andExpect(status().isBadRequest());
        assertEquals(1, countEvents(id));
    }

    @Test
    void hidesOtherClientsHistoryAndRestrictsOperationalActionsToOperators() throws Exception {
        String id = create(client, "private-history").get("id").asText();
        String path = PARCELS + "/" + id;
        mvc.perform(get(path + "/history")).andExpect(status().isUnauthorized());
        mvc.perform(as(get(path + "/history"), otherClient, "CLIENT")).andExpect(status().isNotFound());
        mvc.perform(as(get(path + "/history"), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].actorUsername").doesNotExist());
        mvc.perform(as(get(path + "/history"), operator, "OPERATOR")).andExpect(status().isOk());
        for (String role : List.of("CLIENT", "ADMIN")) {
            String actor = role.equals("CLIENT") ? client : "admin-test";
            mvc.perform(as(get(path + "/transitions"), actor, role)).andExpect(status().isForbidden());
            send(put(path + "/status"), actor, role, Map.of("status", "CANCELLED"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void repeatsOnlyRecordOneEventAndAnIdempotencyKeySurvivesLaterUpdates() throws Exception {
        String id = create(client, "repeated").get("id").asText();
        UUID warehouse = facility("WH", "WAREHOUSE");
        UUID transitionKey = UUID.randomUUID();
        update(id, "AT_WAREHOUSE", warehouse, transitionKey).andExpect(status().isOk());
        update(id, "AT_WAREHOUSE", warehouse, null).andExpect(status().isOk());
        update(id, "IN_TRANSIT", null, null).andExpect(status().isOk());
        update(id, "AT_WAREHOUSE", warehouse, transitionKey).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_TRANSIT"));
        update(id, "CUSTOMS", null, transitionKey).andExpect(status().isConflict());
        assertEquals(3, countEvents(id));
    }

    @Test
    void concurrentIdenticalUpdatesProduceOneTrackingEvent() throws Exception {
        String id = create(client, "concurrent").get("id").asText();
        UUID warehouse = facility("WH", "WAREHOUSE");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> submit = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("concurrent start timed out");
                return update(id, "AT_WAREHOUSE", warehouse, null).andReturn().getResponse().getStatus();
            };
            var first = workers.submit(submit);
            var second = workers.submit(submit);
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            assertEquals(200, first.get(10, TimeUnit.SECONDS));
            assertEquals(200, second.get(10, TimeUnit.SECONDS));
        }
        assertEquals(2, countEvents(id));
        assertEquals(2, notificationCount(client));
    }

    @Test
    void rollbackRestoresStatusAndRemovesTheNewEvent() throws Exception {
        String id = create(client, "rollback-status").get("id").asText();
        UUID warehouse = facility("WH", "WAREHOUSE");
        transaction.executeWithoutResult(tx -> {
            try {
                update(id, "AT_WAREHOUSE", warehouse, UUID.randomUUID()).andExpect(status().isOk());
                assertEquals(2, countEvents(id));
                assertEquals(2, notificationCount(client));
                tx.setRollbackOnly();
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
        assertEquals(1, countEvents(id));
        assertEquals(1, notificationCount(client));
        mvc.perform(as(get(PARCELS + "/" + id), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REGISTERED"));
    }

    @Test
    void customerCodesAreUniqueImmutableAndAssignedOnlyToClients() {
        String code = customerCode(client);
        assertTrue(code.matches("PT-[0-9]{10}"));
        assertNotEquals(code, customerCode(otherClient));
        assertNull(customerCode(operator));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE posttrack_account SET customer_code = ? WHERE username = ?", "PT-9999999999", client));
        assertEquals(code, customerCode(client));
        assertEquals("mock-jwt-fixture", jdbc.queryForObject(
                "SELECT password_hash FROM posttrack_account WHERE username = ?", String.class, client));
    }

    @Test
    @Transactional
    void clientGetsOwnCodeWithOrWithoutDefaultAddressAndWarehouseCanBeReplaced() throws Exception {
        jdbc.update("UPDATE facilities SET default_chinese_warehouse = FALSE WHERE default_chinese_warehouse");
        String code = customerCode(client);
        String otherCode = customerCode(otherClient);
        mvc.perform(as(get(PERSONAL_ADDRESS), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.customerCode").value(code)).andExpect(jsonPath("$.address").doesNotExist());
        JsonNode first = publishWarehouse("WA", "Test recipient");
        mvc.perform(as(get(PERSONAL_ADDRESS).param("clientCode", otherCode), client, "CLIENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.customerCode").value(code))
                .andExpect(jsonPath("$.address.recipient").value("Test recipient (" + code + ")"))
                .andExpect(jsonPath("$.address.countryCode").value("CN"))
                .andExpect(jsonPath("$.address.province").value("Test province"))
                .andExpect(jsonPath("$.address.streetAddress").value("Test street"))
                .andExpect(jsonPath("$.address.postalCode").value("000001"));
        mvc.perform(as(get(PERSONAL_ADDRESS), otherClient, "CLIENT"))
                .andExpect(jsonPath("$.address.recipient").value("Test recipient (" + otherCode + ")"));

        JsonNode second = publishWarehouse("WB", "Second test recipient");
        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "SELECT default_chinese_warehouse FROM facilities WHERE id = ?", Boolean.class,
                UUID.fromString(first.get("id").asText())));
        mvc.perform(as(get(PERSONAL_ADDRESS), client, "CLIENT"))
                .andExpect(jsonPath("$.address.recipient").value("Second test recipient (" + code + ")"));
        send(put(FACILITIES + "/" + second.get("id").asText()), "admin-test", "ADMIN",
                Map.of("name", "Warehouse", "city", "Test city", "address", "Test street", "active", false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.warehouseAddress.defaultChineseWarehouse").value(false));
        mvc.perform(as(get(PERSONAL_ADDRESS), client, "CLIENT")).andExpect(jsonPath("$.address").doesNotExist());
    }

    @Test
    void defaultAddressRequiresWarehouseAndCompleteChineseDetails() throws Exception {
        Map<String, Object> details = address("Test recipient");
        send(post(FACILITIES), "admin-test", "ADMIN", Map.of("code", "PT-" + key, "type", "PICKUP_POINT",
                "name", "Pickup", "city", "Test city", "address", "Test street", "warehouseAddress", details))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION"));
        send(post(FACILITIES), "admin-test", "ADMIN", Map.of("code", "WH-" + key, "type", "WAREHOUSE",
                "name", "Warehouse", "city", "Test city", "address", "Test street",
                "warehouseAddress", Map.of("countryCode", "CN", "defaultChineseWarehouse", true)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.correlationId").value(CORRELATION));
    }

    @Test
    void operatorFindsActiveClientAndRegistersParcelUsingCustomerCode() throws Exception {
        String code = customerCode(client);
        mvc.perform(as(get(CLIENT_LOOKUP + code.toLowerCase(Locale.ROOT)), operator, "OPERATOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.customerCode").value(code))
                .andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.phone").doesNotExist());
        var payload = Map.of("clientCode", code, "marketplace", "shop", "externalTrackingNumber", external("code"));
        JsonNode parcel = body(send(post(PARCELS + "/on-behalf"), operator, "OPERATOR", payload)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.clientUsername").value(client)));
        mvc.perform(as(get(PARCELS + "/" + parcel.get("id").asText()), otherClient, "CLIENT"))
                .andExpect(status().isNotFound());
        jdbc.update("UPDATE posttrack_account SET active = FALSE WHERE username = ?", client);
        mvc.perform(as(get(CLIENT_LOOKUP + code), operator, "OPERATOR")).andExpect(status().isNotFound());
        send(post(PARCELS + "/on-behalf"), operator, "OPERATOR", payload).andExpect(status().isBadRequest());
    }

    @Test
    void accessToPersonalAddressLookupAndPublishingIsRoleScoped() throws Exception {
        String lookup = CLIENT_LOOKUP + customerCode(client);
        mvc.perform(get(PERSONAL_ADDRESS)).andExpect(status().isUnauthorized());
        mvc.perform(get(lookup)).andExpect(status().isUnauthorized());
        mvc.perform(as(get(lookup), client, "CLIENT")).andExpect(status().isForbidden());
        mvc.perform(as(get(lookup), "admin-test", "ADMIN")).andExpect(status().isForbidden());
        mvc.perform(as(get(PERSONAL_ADDRESS), operator, "OPERATOR")).andExpect(status().isForbidden());
        mvc.perform(as(get(PERSONAL_ADDRESS), "admin-test", "ADMIN")).andExpect(status().isForbidden());
        send(post(FACILITIES), operator, "OPERATOR", Map.of("warehouseAddress", address("Test recipient")))
                .andExpect(status().isForbidden());
        send(post(PARCELS + "/on-behalf"), client, "CLIENT", Map.of("clientCode", customerCode(otherClient)))
                .andExpect(status().isForbidden());
    }

    private JsonNode publishWarehouse(String prefix, String recipient) throws Exception {
        var facility = body(send(post(FACILITIES), "admin-test", "ADMIN", Map.of(
                        "code", prefix + "-" + key, "type", "WAREHOUSE", "name", "Warehouse",
                        "city", "Test city", "address", "Test street", "warehouseAddress", address(recipient)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.warehouseAddress.defaultChineseWarehouse").value(true)));
        facilities.add(UUID.fromString(facility.get("id").asText()));
        return facility;
    }

    private static Map<String, Object> address(String recipient) {
        return Map.of("countryCode", "cn", "province", "Test province", "postalCode", "000001",
                "recipient", recipient, "contactPhone", "+86000000000", "defaultChineseWarehouse", true);
    }

    private String customerCode(String username) {
        return jdbc.queryForObject("SELECT customer_code FROM posttrack_account WHERE username = ?", String.class, username);
    }

    @Test
    void clientQuotesActiveTariffAndCannotManageOrFinalize() throws Exception {
        UUID tariff = createTariff("Initial rate", "10.00", "5.00", true);
        mvc.perform(as(get(TARIFFS), client, "CLIENT")).andExpect(status().isForbidden());
        mvc.perform(as(get(TARIFFS), operator, "OPERATOR")).andExpect(status().isForbidden());
        send(post(TARIFFS), client, "CLIENT", tariff("Unauthorized", "1", "0", true, "KZT"))
                .andExpect(status().isForbidden());
        send(post(TARIFFS + "/quote"), client, "CLIENT", Map.of("route", DELIVERY_ROUTE, "weightKg", "0.125"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value("5.00"))
                .andExpect(jsonPath("$.tariffId").value(tariff.toString()))
                .andExpect(jsonPath("$.finalizedAt").doesNotExist());
        String id = create(client, "forbidden-price").get("id").asText();
        send(put(PARCELS + "/" + id + "/delivery-price"), client, "CLIENT", DELIVERY_ROUTE)
                .andExpect(status().isForbidden());
        send(put(TARIFFS + "/" + tariff), "admin-test", "ADMIN", tariff("Inactive", "10", "5", false, "KZT"))
                .andExpect(status().isOk());
        send(post(TARIFFS + "/quote"), client, "CLIENT", Map.of("route", DELIVERY_ROUTE, "weightKg", "1"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("no active tariff for route"));
    }

    @Test
    void validatesMinimumCurrencyAndExclusiveActiveRoute() throws Exception {
        send(post(TARIFFS), "admin-test", "ADMIN", tariff("Negative minimum", "10", "-1", true, "KZT"))
                .andExpect(status().isBadRequest());
        send(post(TARIFFS), "admin-test", "ADMIN", tariff("Wrong currency", "10", "1", true, "USD"))
                .andExpect(status().isBadRequest());
        createTariff("Active", "10.00", "0", true);
        send(post(TARIFFS), "admin-test", "ADMIN", tariff("Duplicate", "1", "0", true, "KZT"))
                .andExpect(status().isConflict());
        UUID inactive = createTariff("Inactive", "2", "0", false);
        send(put(TARIFFS + "/" + inactive), "admin-test", "ADMIN", tariff("Conflict", "2", "0", true, "KZT"))
                .andExpect(status().isConflict());
        send(post(TARIFFS + "/quote"), client, "CLIENT", Map.of("route", DELIVERY_ROUTE, "weightKg", "0.0009"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void finalizedChargeKeepsOriginalSnapshotEvenWhenTariffAndMeasuredWeightChange() throws Exception {
        UUID tariff = createTariff("Original rate", "10.00", "0", true);
        String id = create(client, "final-price").get("id").asText();
        String path = PARCELS + "/" + id;
        send(put(path + "/delivery-price"), operator, "OPERATOR", DELIVERY_ROUTE).andExpect(status().isConflict());
        send(put(path + "/details"), operator, "OPERATOR", Map.of("weightKg", "1.001")).andExpect(status().isOk());
        JsonNode charge = body(send(put(path + "/delivery-price"), operator, "OPERATOR", DELIVERY_ROUTE)
                .andExpect(status().isOk()).andExpect(jsonPath("$.deliveryCharge.amount").value("10.01"))
                .andExpect(jsonPath("$.deliveryCharge.finalizedAt").isNotEmpty())).get("deliveryCharge");
        send(put(TARIFFS + "/" + tariff), "admin-test", "ADMIN", tariff("Changed rate", "20", "0", true, "KZT"))
                .andExpect(status().isOk());
        send(put(path + "/details"), operator, "OPERATOR", Map.of("weightKg", "2.000")).andExpect(status().isOk());
        var replay = body(send(put(path + "/delivery-price"), "admin-test", "ADMIN", DELIVERY_ROUTE)
                .andExpect(status().isOk())).get("deliveryCharge");
        assertEquals(charge, replay);
        mvc.perform(as(get(NOTIFICATIONS), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].type").value("DELIVERY_PRICE_FINALIZED"))
                .andExpect(jsonPath("$.items[0].messageParams.amount").value("10.01"))
                .andExpect(jsonPath("$.items[0].messageParams.currency").value("KZT"));
        send(put(path + "/delivery-price"), operator, "OPERATOR",
                Map.of("originCountry", "IS", "destinationCountry", "KZ")).andExpect(status().isConflict());
        mvc.perform(as(get(path), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryCharge.amount").value("10.01"))
                .andExpect(jsonPath("$.deliveryCharge.tariffName").value("Original rate"))
                .andExpect(jsonPath("$.deliveryCharge.weightKg").value(1.001));
        mvc.perform(as(get(path), otherClient, "CLIENT")).andExpect(status().isNotFound());
    }

    private UUID createTariff(String name, String price, String minimum, boolean active) throws Exception {
        var result = body(send(post(TARIFFS), "admin-test", "ADMIN", tariff(name, price, minimum, active, "KZT"))
                .andExpect(status().isCreated()));
        var id = UUID.fromString(result.get("id").asText());
        tariffs.add(id);
        return id;
    }

    private static Map<String, Object> tariff(String name, String price, String minimum, boolean active, String currency) {
        return Map.of("name", name, "route", DELIVERY_ROUTE, "pricePerKg", price, "minimumCharge", minimum,
                "currency", currency, "active", active);
    }

    @Test
    void exactTrackingLookupIsScopedReadOnlyAndUsesOnlyInternalTrackingNumbers() throws Exception {
        JsonNode parcel = create(client, "scan-lookup");
        String lookup = PARCELS + "/lookup";
        String id = parcel.get("id").asText();
        String code = parcel.get("trackingNumber").asText();
        mvc.perform(get(lookup).param("trackingNumber", code)).andExpect(status().isUnauthorized());
        mvc.perform(as(get(lookup).param("trackingNumber", code), otherClient, "CLIENT"))
                .andExpect(status().isNotFound());
        for (String role : List.of("CLIENT", "OPERATOR", "ADMIN")) {
            String actor = switch (role) {
                case "CLIENT" -> client;
                case "OPERATOR" -> operator;
                default -> "admin-test";
            };
            mvc.perform(as(get(lookup).param("trackingNumber", "  " + code.toLowerCase(Locale.ROOT) + "  "), actor, role))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id))
                    .andExpect(jsonPath("$.status").value("REGISTERED"));
        }
        mvc.perform(as(get(lookup).param("trackingNumber", "PT-" + "0".repeat(32)), operator, "OPERATOR"))
                .andExpect(status().isNotFound());
        mvc.perform(as(get(lookup).param("trackingNumber", external("scan-lookup")), operator, "OPERATOR"))
                .andExpect(status().isBadRequest());
        assertEquals(1, countEvents(id));
    }

    @ParameterizedTest
    @CsvSource({"qr, QR_CODE", "barcode, CODE_128"})
    void protectedPngLabelsDecodeToOnlyTheTrackingNumber(String endpoint, BarcodeFormat format) throws Exception {
        JsonNode parcel = create(client, "label-" + endpoint);
        String tracking = parcel.get("trackingNumber").asText();
        String path = PARCELS + "/" + parcel.get("id").asText() + "/label/" + endpoint;
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(as(get(path), otherClient, "CLIENT")).andExpect(status().isNotFound());
        mvc.perform(as(get(PARCELS + "/" + UUID.randomUUID() + "/label/" + endpoint), operator, "OPERATOR"))
                .andExpect(status().isNotFound());

        for (String role : List.of("CLIENT", "OPERATOR", "ADMIN")) {
            String actor = switch (role) {
                case "CLIENT" -> client;
                case "OPERATOR" -> operator;
                default -> "admin-test";
            };
            byte[] png = mvc.perform(as(get(path), actor, role))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "image/png"))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(header().string("X-Correlation-Id", CORRELATION))
                    .andExpect(header().string("Content-Disposition", "inline; filename=\"" + tracking + "-" + endpoint + ".png\""))
                    .andReturn().getResponse().getContentAsByteArray();
            var image = ImageIO.read(new ByteArrayInputStream(png));
            int width = image.getWidth();
            int height = image.getHeight();
            var source = new RGBLuminanceSource(width, height, image.getRGB(0, 0, width, height, null, 0, width));
            var decoded = new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(source)),
                    Map.of(DecodeHintType.POSSIBLE_FORMATS, List.of(format)));
            assertEquals(format, decoded.getBarcodeFormat());
            assertEquals(tracking, decoded.getText());
        }
    }

    @Test
    void notificationReadsAreAuthenticatedOwnerScopedAndIdempotent() throws Exception {
        create(client, "older");
        var newParcel = create(client, "newer");
        create(otherClient, "other-notice");
        var latest = body(mvc.perform(as(get(NOTIFICATIONS), client, "CLIENT")).andExpect(status().isOk()))
                .path("items").get(0);
        String ownRead = NOTIFICATIONS + "/" + latest.get("id").asText() + "/read";

        mvc.perform(get(NOTIFICATIONS)).andExpect(status().isUnauthorized());
        mvc.perform(get(NOTIFICATIONS + "/unread-count")).andExpect(status().isUnauthorized());
        mvc.perform(patch(ownRead)).andExpect(status().isUnauthorized());
        mvc.perform(patch(NOTIFICATIONS + "/read-all")).andExpect(status().isUnauthorized());
        mvc.perform(as(patch(ownRead), otherClient, "CLIENT")).andExpect(status().isNotFound());
        mvc.perform(as(patch(ownRead), "admin-test", "ADMIN")).andExpect(status().isNotFound());
        mvc.perform(as(get(NOTIFICATIONS + "/unread-count"), client, "CLIENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(2));
        mvc.perform(as(patch(ownRead), client, "CLIENT")).andExpect(status().isNoContent());
        String readAt = body(mvc.perform(as(get(NOTIFICATIONS), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].parcelId").value(newParcel.get("id").asText()))
                .andExpect(jsonPath("$.items[0].read").value(true))
                .andExpect(jsonPath("$.items[1].read").value(false))).path("items").get(0).get("readAt").asText();

        mvc.perform(as(patch(ownRead), client, "CLIENT")).andExpect(status().isNoContent());
        mvc.perform(as(get(NOTIFICATIONS + "/unread-count"), client, "CLIENT"))
                .andExpect(jsonPath("$.unreadCount").value(1));
        mvc.perform(as(patch(NOTIFICATIONS + "/read-all"), client, "CLIENT")).andExpect(status().isNoContent());
        mvc.perform(as(get(NOTIFICATIONS), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].readAt").value(readAt))
                .andExpect(jsonPath("$.items[1].readAt").isNotEmpty())
                .andExpect(jsonPath("$.items[1].read").value(true));
        mvc.perform(as(get(NOTIFICATIONS + "/unread-count"), client, "CLIENT"))
                .andExpect(jsonPath("$.unreadCount").value(0));
        mvc.perform(as(get(NOTIFICATIONS + "/unread-count"), otherClient, "CLIENT"))
                .andExpect(jsonPath("$.unreadCount").value(1));
    }

    @Test
    void notificationsPaginateNewestFirstAndIncludeCancellation() throws Exception {
        String id = create(client, "notice-cancel").get("id").asText();
        update(id, "CANCELLED", null, null).andExpect(status().isOk());
        update(id, "DELIVERED", null, null).andExpect(status().isConflict());
        mvc.perform(as(get(NOTIFICATIONS).param("size", "1"), client, "CLIENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].type").value("PARCEL_CANCELLED"))
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(header().string("X-Correlation-Id", CORRELATION));
        mvc.perform(as(get(NOTIFICATIONS).param("size", "1").param("page", "1"), client, "CLIENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].type").value("PARCEL_REGISTERED"))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(as(get(NOTIFICATIONS).param("size", "101"), client, "CLIENT"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get(NOTIFICATIONS).param("page", "-1"), client, "CLIENT"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get(NOTIFICATIONS), otherClient, "CLIENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void uniqueEventReferenceKeepsOneNotificationOnPublicationReplay() throws Exception {
        var parcel = create(client, "notice-replay");
        UUID id = UUID.fromString(parcel.get("id").asText());
        long event = jdbc.queryForObject("SELECT id FROM parcel_events WHERE parcel_id = ?", Long.class, id);
        transaction.executeWithoutResult(tx -> notifications.parcelEvent(client, id,
                parcel.get("trackingNumber").asText(), event, ParcelStatus.REGISTERED, Instant.now()));
        assertEquals(1, notificationCount(client));
    }

    @Test
    void priceFinalizationRollbackLeavesNoPriceNotification() throws Exception {
        createTariff("Rollback rate", "10.00", "0", true);
        String path = PARCELS + "/" + create(client, "notice-price-rollback").get("id").asText();
        send(put(path + "/details"), operator, "OPERATOR", Map.of("weightKg", "1.500")).andExpect(status().isOk());
        transaction.executeWithoutResult(tx -> {
            try {
                send(put(path + "/delivery-price"), operator, "OPERATOR", DELIVERY_ROUTE).andExpect(status().isOk());
                assertEquals(2, notificationCount(client));
                tx.setRollbackOnly();
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
        assertEquals(1, notificationCount(client));
        mvc.perform(as(get(path), client, "CLIENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryCharge").doesNotExist());
    }

    private int notificationCount(String recipient) {
        return jdbc.queryForObject("SELECT count(*) FROM notifications WHERE recipient_account_id = ?",
                Integer.class, recipient);
    }

    private int countEvents(String id) {
        return jdbc.queryForObject("SELECT count(*) FROM parcel_events WHERE parcel_id = ?",
                Integer.class, UUID.fromString(id));
    }

    private ResultActions update(String id, String next, UUID facilityId, UUID transitionKey) throws Exception {
        var request = put(PARCELS + "/" + id + "/status");
        if (transitionKey != null) request.header("Idempotency-Key", transitionKey.toString());
        var data = facilityId == null ? Map.of("status", next) : Map.of("status", next, "facilityId", facilityId);
        return send(request, operator, "OPERATOR", data);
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
