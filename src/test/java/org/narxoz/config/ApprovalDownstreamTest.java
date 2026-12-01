package org.narxoz.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.narxoz.domain.RequestId;
import org.narxoz.domain.RequestStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class ApprovalDownstreamTest {
    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private static final String CORRELATION_ID = "purchase-4421";
    private static final AtomicInteger downstreamCalls = new AtomicInteger();
    private static final AtomicInteger downstreamStatus = new AtomicInteger(204);
    private static final AtomicReference<BudgetPost> lastPost = new AtomicReference<>();
    private static final AtomicReference<CountDownLatch> responseGate =
            new AtomicReference<>(new CountDownLatch(0));
    private static final HttpServer downstream = startDownstream();

    @Autowired MockMvc mvc;
    @Autowired RequestService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired MeterRegistry meters;

    private RequestId id;
    private String businessKey;

    @DynamicPropertySource
    static void downstreamUrl(DynamicPropertyRegistry properties) {
        properties.add("app.downstream.base-url", () -> "http://127.0.0.1:" + downstream.getAddress().getPort());
    }

    @BeforeEach
    void createDraft() {
        downstreamCalls.set(0);
        downstreamStatus.set(204);
        lastPost.set(null);
        id = RequestId.newId();
        businessKey = "LAB6-" + id.value();
        service.register(id, businessKey, "Budget test request");
    }

    @AfterEach
    void removeDraft() {
        jdbc.update("DELETE FROM purchase_request WHERE business_key = ?", businessKey);
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop(0);
    }

    @Test
    void successfulApprovalCommitsAndRepeatDoesNotPostAgain() throws Exception {
        approveAsManager().andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertEquals(RequestStatus.APPROVED, service.require(id).status());

        approveAsManager().andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

        assertBudgetPost();
        var timer = meters.find("http.client.requests").tags("method", "POST", "uri", "/budget/check").timer();
        assertNotNull(timer, "The Boot RestClient builder must record the budget request");
        assertTrue(timer.count() > 0);
    }

    @ParameterizedTest
    @CsvSource({
            "503, 503, DOWNSTREAM, downstream unavailable",
            "429, 503, DOWNSTREAM, downstream unavailable",
            "400, 422, DOWNSTREAM_REJECTED, downstream rejected the request"
    })
    void downstreamErrorKeepsTheDraft(int upstream, int expected, String code, String message, CapturedOutput output)
            throws Exception {
        downstreamStatus.set(upstream);
        assertFailureKeepsDraft(expected, code, message, output);
    }

    @Test
    void downstreamTimeoutKeepsTheDraft(CapturedOutput output) throws Exception {
        var gate = new CountDownLatch(1);
        responseGate.set(gate);
        try {
            assertFailureKeepsDraft(503, "DOWNSTREAM", "downstream unavailable", output);
        } finally {
            responseGate.set(new CountDownLatch(0));
            gate.countDown();
        }
    }

    private void assertFailureKeepsDraft(int expected, String code, String message, CapturedOutput output)
            throws Exception {
        approveAsManager()
                .andExpect(status().is(expected))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.message").value(message))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION_ID));

        assertEquals(RequestStatus.DRAFT, service.require(id).status());
        assertBudgetPost();
        assertTrue(output.getOut().lines().anyMatch(line -> line.contains("correlationId=" + CORRELATION_ID)
                && line.endsWith(message) && !line.contains("Budget test request") && !line.contains("Bearer")));
    }

    private ResultActions approveAsManager() throws Exception {
        return mvc.perform(post("/api/v1/purchase-requests/{id}/approve", id.value())
                        .header(CORRELATION_HEADER, CORRELATION_ID)
                        .with(jwt().jwt(token -> token.subject("manager")).authorities(() -> "ROLE_MANAGER")))
                .andExpect(header().string(CORRELATION_HEADER, CORRELATION_ID));
    }

    private void assertBudgetPost() throws IOException {
        assertEquals(1, downstreamCalls.get());
        BudgetPost request = lastPost.get();
        assertNotNull(request);
        assertEquals("POST", request.method());
        assertEquals(CORRELATION_ID, request.correlationId());
        var expected = json.valueToTree(Map.of("requestId", id.value(), "businessKey", businessKey));
        assertEquals(expected, json.readTree(request.body()));
    }

    private static HttpServer startDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/budget/check", exchange -> {
                try (exchange) {
                    downstreamCalls.incrementAndGet();
                    lastPost.set(new BudgetPost(exchange.getRequestMethod(),
                            exchange.getRequestHeaders().getFirst(CORRELATION_HEADER),
                            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                    if (responseGate.get().await(5, TimeUnit.SECONDS)) {
                        exchange.sendResponseHeaders(downstreamStatus.get(), -1);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private record BudgetPost(String method, String correlationId, String body) {
    }
}
