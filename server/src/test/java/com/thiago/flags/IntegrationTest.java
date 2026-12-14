package com.thiago.flags;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** One PostgreSQL for all tests, and a real port so the SDK can connect. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "flags.admin-token=test-admin",
        "flags.sdk-keys.production=prod-key",
        "flags.sdk-keys.sandbox=sandbox-key"})
@AutoConfigureMockMvc
abstract class IntegrationTest {
    static final String ADMIN = "test-admin";

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    static {
        POSTGRES.start();
    }

    @Autowired FlagStore store;
    @Autowired MockMvcTester http;
    @LocalServerPort int port;

    String url() {
        return "http://localhost:" + port;
    }

    /** Each test works on its own flag. */
    String newFlag() {
        String key = "flag-" + UUID.randomUUID();
        store.create(key, "test", "test");
        return key;
    }

    static FlagStore.Config on(int rollout) {
        return new FlagStore.Config(true, rollout, List.of());
    }

    void set(String environment, String key, FlagStore.Config config) {
        store.update(environment, key, config, store.flag(environment, key).version(), "test");
    }

    MvcTestResult call(HttpMethod method, String uri, String token, String body) {
        var request = http.method(method).uri(uri);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return request.exchange();
    }
}
