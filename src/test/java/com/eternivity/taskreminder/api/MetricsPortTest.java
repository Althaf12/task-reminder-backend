package com.eternivity.taskreminder.api;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Metrics are for the private dashboard: only on the management port, never on the port the internet reaches. */
class MetricsPortTest extends ApiTestBase {

    @Value("${local.management.port}")
    int managementPort;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> fetch(int onPort, String path, boolean signedIn) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + onPort + path));
        if (signedIn) {
            b.header("Cookie", "access_token=" + Jwts.builder().subject(UUID.randomUUID().toString()).claim("type", "access")
                    .expiration(new Date(System.currentTimeMillis() + 600_000))
                    .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact());
        }
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void theAppPortDoesNotServeThem() throws Exception {
        assertThat(managementPort).isNotEqualTo(port);
        for (String path : new String[]{"/actuator", "/actuator/health", "/actuator/prometheus", "/actuator/env"}) {
            for (boolean signedIn : new boolean[]{false, true}) {
                HttpResponse<String> r = fetch(port, path, signedIn);
                assertThat(r.statusCode()).as(path + ", signed in: " + signedIn).isIn(401, 404);
                assertThat(r.body()).doesNotContain("jvm_memory");
            }
        }
    }

    @Test
    void theManagementPortServesOnlyHealthAndMetrics() throws Exception {
        String id = UUID.randomUUID().toString();
        assertThat(fetch(port, "/api/v1/tasks/" + id, true).headers().firstValue("X-Request-Id")).isPresent();

        HttpResponse<String> metrics = fetch(managementPort, "/actuator/prometheus", false);
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains("http_server_requests_seconds_bucket{application=\"task-reminder\"", "hikaricp_connections_active{")
                .doesNotContain(id);
        assertThat(fetch(managementPort, "/actuator/health", false).statusCode()).isEqualTo(200);
        assertThat(fetch(managementPort, "/actuator/env", false).statusCode()).isIn(401, 404);
    }
}
