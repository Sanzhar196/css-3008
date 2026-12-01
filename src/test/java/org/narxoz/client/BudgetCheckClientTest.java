package org.narxoz.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.narxoz.domain.DownstreamRejected;
import org.narxoz.domain.DownstreamUnavailable;
import org.narxoz.domain.RequestId;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BudgetCheckClientTest {
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void readTimeoutOnARealSocketIsUnavailable() {
        respond(204, 1000);
        var client = client(Duration.ofMillis(200));

        assertThrows(DownstreamUnavailable.class, () -> client.check(RequestId.newId(), "PR-TIMEOUT"));
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 503})
    void unavailableResponseIsNotRetried(int status) {
        respond(status, 0);
        var client = client(Duration.ofSeconds(2));

        assertThrows(DownstreamUnavailable.class, () -> client.check(RequestId.newId(), "PR-UNAVAILABLE"));
        assertEquals(1, calls.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {302, 400, 409})
    void rejectedResponseIsNotRetriedOrRedirected(int status) {
        respond(status, 0);
        var client = client(Duration.ofSeconds(2));

        assertThrows(DownstreamRejected.class, () -> client.check(RequestId.newId(), "PR-REJECTED"));
        assertEquals(1, calls.get());
    }

    private void respond(int status, long delayMillis) {
        server.createContext("/budget/check", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                exchange.getRequestBody().readAllBytes();
                if (delayMillis > 0) {
                    Thread.sleep(delayMillis);
                }
                if (status == 302) {
                    exchange.getResponseHeaders().set("Location", "/budget/check");
                }
                exchange.sendResponseHeaders(status, -1);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
    }

    private BudgetCheckClient client(Duration timeout) {
        var properties = new DownstreamProperties("http://127.0.0.1:" + server.getAddress().getPort(), timeout);
        return new BudgetCheckClient(RestClient.builder(), properties);
    }
}
