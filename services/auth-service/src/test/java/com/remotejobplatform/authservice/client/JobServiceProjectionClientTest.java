package com.remotejobplatform.authservice.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/**
 * Regression: job-service đọc payload bằng snake_case.
 * Nếu đổi tên field mà quên @JsonProperty, e2e sẽ fail với 422 profile_version.
 */
class JobServiceProjectionClientTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void fetchesJobCountsWithInternalToken() throws Exception {
        startStub(200, "{\"counts\":{\"1\":3,\"2\":0}}");
        JobServiceProjectionClient client = new JobServiceProjectionClient(baseUrl(), "test-token", 1000);

        assertThat(client.fetchJobCounts(List.of(1L, 2L)))
                .containsEntry(1L, 3L)
                .containsEntry(2L, 0L);
    }

    @Test
    void returnsNullWhenJobCountsRejected() throws Exception {
        startStub(401, "{\"error\":{\"code\":\"internal.unauthorized\"}}");
        JobServiceProjectionClient client = new JobServiceProjectionClient(baseUrl(), "test-token", 1000);

        assertThat(client.fetchJobCounts(List.of(1L))).isNull();
    }

    @Test
    void payloadSerializesToSnakeCase() {
        JobServiceProjectionClient.ProjectionPayload payload =
                new JobServiceProjectionClient.ProjectionPayload(
                        3L,
                        "Corp",
                        "ACTIVE",
                        List.of(Map.of("channel", "email", "value", "hr@corp.vn")));

        String json = JsonMapper.builder().build().writeValueAsString(payload);

        assertThat(json)
                .contains("\"profile_version\":3")
                .contains("\"company_name\":\"Corp\"")
                .contains("\"account_status\":\"ACTIVE\"")
                .contains("\"contacts\"")
                .doesNotContain("profileVersion")
                .doesNotContain("companyName")
                .doesNotContain("accountStatus");
    }

    private void startStub(int status, String body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/internal/hr-profiles/job-counts", exchange -> {
            String token = exchange.getRequestHeaders().getFirst("X-Internal-Token");
            boolean authorized = "test-token".equals(token);
            int actualStatus = authorized ? status : 401;
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(actualStatus, actualStatus == 200 ? payload.length : -1);
            if (actualStatus == 200) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(payload);
                }
            }
            exchange.close();
        });
        server.start();
    }

    private String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }
}
