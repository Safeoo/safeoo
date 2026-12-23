package com.safeoo.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "safeoo.ingest.cron=-", "safeoo.recall.cron=-",
    "management.prometheus.metrics.export.enabled=true",
    "spring.datasource.hikari.maximum-pool-size=2", "spring.datasource.hikari.minimum-idle=0"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PrometheusMetricsEndpointTest {

    @Value("${local.server.port}")
    int port;

    @Autowired
    MockMvc mockMvc;

    @Test
    void anonymousScrapeIncludesHttpHistogram() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<String> api = getHttp(client, "/api/ops/dashboard");
        assertThat(api.statusCode()).isEqualTo(401);

        HttpResponse<String> scrape = getHttp(client, "/actuator/prometheus");
        assertThat(scrape.statusCode()).isEqualTo(200);
        assertThat(scrape.body()).contains("http_server_requests_seconds_count", "http_server_requests_seconds_bucket");
    }

    @Test
    void healthDetailsRemainRestrictedToAdmin() throws Exception {
        HttpResponse<String> anonymous = getHttp(HttpClient.newHttpClient(), "/actuator/health");
        assertThat(anonymous.statusCode()).isEqualTo(200);
        assertThat(anonymous.body()).contains("\"status\":\"UP\"").doesNotContain("\"components\"");

        String admin = mockMvc.perform(get("/actuator/health").with(user("admin").roles("ADMIN")))
            .andReturn().getResponse().getContentAsString();
        assertThat(admin).contains("\"components\"");
    }

    private HttpResponse<String> getHttp(HttpClient client, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
