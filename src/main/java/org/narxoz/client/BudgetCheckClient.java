package org.narxoz.client;

import org.narxoz.domain.BudgetCheckPort;
import org.narxoz.domain.DownstreamRejected;
import org.narxoz.domain.DownstreamUnavailable;
import org.narxoz.domain.RequestId;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

public class BudgetCheckClient implements BudgetCheckPort {
    private final RestClient client;

    public BudgetCheckClient(RestClient.Builder builder, DownstreamProperties properties) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.timeout());
        factory.setReadTimeout(properties.timeout());
        this.client = builder
                .baseUrl(properties.baseUrl())
                .requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    String id = MDC.get("correlationId");
                    if (id != null) {
                        request.getHeaders().set("X-Correlation-Id", id);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }

    @Override
    public void check(RequestId id, String businessKey) {
        try {
            client.post()
                    .uri("/budget/check")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new BudgetCheckRequest(id.value(), businessKey))
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                        var status = response.getStatusCode();
                        String message = "downstream " + status.value();
                        if (status.isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS) || status.is5xxServerError()) {
                            throw new DownstreamUnavailable(message);
                        }
                        throw new DownstreamRejected(message);
                    })
                    .toBodilessEntity();
        } catch (ResourceAccessException ex) {
            throw new DownstreamUnavailable("downstream connection failed");
        }
    }

    private record BudgetCheckRequest(String requestId, String businessKey) {
    }
}
