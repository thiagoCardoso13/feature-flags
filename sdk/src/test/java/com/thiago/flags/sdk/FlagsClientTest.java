package com.thiago.flags.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The client against a stand-in server, including the ways a real one can misbehave. */
class FlagsClientTest {
    private HttpServer server;
    private volatile int status = 200;
    private volatile int version = 1;
    private volatile boolean enabled = true;
    private final AtomicInteger notModified = new AtomicInteger();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/sdk/ruleset", exchange -> {
            String etag = "\"" + version + "\"";
            if (status == 200 && etag.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                notModified.incrementAndGet();
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }
            byte[] body = """
                    {"version":%d,"somethingNew":true,"flags":{"x":{"key":"x","enabled":%s,"rollout":10000,"rules":[]}}}"""
                    .formatted(version, enabled).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("ETag", etag);
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // Each connection reports the current version and closes, so the client has to reconnect.
        server.createContext("/sdk/stream", exchange -> {
            byte[] body = ("event:version\ndata:" + version + "\n\ndata:not-a-number\n\n")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private FlagsClient.Builder client() {
        return FlagsClient.builder("http://localhost:" + server.getAddress().getPort(), "key");
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out");
            Thread.sleep(5);
        }
    }

    @Test
    void reconnectsTheStreamAndPicksUpChanges() throws Exception {
        try (var flags = client().pollInterval(Duration.ofHours(1)).build()) {
            assertTrue(flags.isEnabled("x", User.of("u"), false));
            enabled = false;
            version = 2;
            await(() -> flags.version() == 2);
            assertFalse(flags.isEnabled("x", User.of("u"), true));
        }
    }

    @Test
    void keepsTheLastRulesetWhenTheServerFails() {
        try (var flags = client().streaming(false).build()) {
            flags.refresh();
            assertEquals(1, notModified.get());
            status = 500;
            version = 2;
            flags.refresh();
            assertEquals(1, flags.version());
            server.stop(0);
            flags.refresh();
            assertTrue(flags.isEnabled("x", User.of("u"), false));
        }
    }

    @Test
    void doesNothingAfterClose() {
        var flags = client().build();
        flags.close();
        version = 2;
        flags.refresh();
        assertEquals(1, flags.version());
    }
}
