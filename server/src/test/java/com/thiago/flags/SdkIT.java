package com.thiago.flags;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

import com.thiago.flags.sdk.Evaluation;
import com.thiago.flags.sdk.FlagsClient;
import com.thiago.flags.sdk.User;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SdkIT extends IntegrationTest {
    private static final User USER = User.of("user-1");

    @Autowired ChangeStream changes;

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("timed out").isLessThan(deadline);
            Thread.sleep(5);
        }
    }

    @Test
    void changesArriveOverTheStream() throws Exception {
        String key = newFlag();
        // Polling is set to an hour, so only the stream can deliver the change in time.
        try (var client = FlagsClient.builder(url(), "prod-key").pollInterval(Duration.ofHours(1)).build()) {
            assertThat(client.isReady()).isTrue();
            assertThat(client.isEnabled(key, USER, true)).isFalse();
            await(() -> changes.subscriberCount() > 0);
            set("production", key, on(10_000));
            await(() -> client.isEnabled(key, USER, false));
            set("production", key, new FlagStore.Config(false, 10_000, java.util.List.of()));
            await(() -> !client.isEnabled(key, USER, true));
            changes.heartbeat();
        }
    }

    @Test
    void changesArriveByPollingToo() throws Exception {
        String key = newFlag();
        try (var client = FlagsClient.builder(url() + "/", "sandbox-key")
                .streaming(false).pollInterval(Duration.ofMillis(50)).build()) {
            set("sandbox", key, on(10_000));
            await(() -> client.isEnabled(key, USER, false));
            assertThat(client.version()).isEqualTo(store.ruleset("sandbox").version());
        }
    }

    @Test
    void anUnchangedRulesetIsNotSentAgain() {
        var first = http.get().uri("/sdk/ruleset").header("Authorization", "Bearer prod-key").exchange();
        String etag = first.getResponse().getHeader("ETag");
        assertThat(http.get().uri("/sdk/ruleset").header("Authorization", "Bearer prod-key")
                .header("If-None-Match", etag)).hasStatus(304);
    }

    @Test
    void anUnknownFlagOrAnUnreachableServerGivesTheFallback() {
        try (var client = FlagsClient.builder("http://localhost:1", "prod-key").build()) {
            assertThat(client.isReady()).isFalse();
            assertThat(client.version()).isEqualTo(-1);
            assertThat(client.isEnabled("anything", USER, true)).isTrue();
        }
        try (var client = FlagsClient.builder(url(), "prod-key").streaming(false).build()) {
            assertThat(client.evaluate("missing", USER).reason()).isEqualTo(Evaluation.Reason.NOT_FOUND);
            assertThat(client.isEnabled("missing", USER, true)).isTrue();
        }
    }

    @Test
    void sdkKeysCanBeRotatedAndOldOnesStopWorking() {
        assertThat(call(GET, "/sdk/ruleset", null, null)).hasStatus(401);
        assertThat(call(GET, "/sdk/ruleset", "nope", null)).hasStatus(401);
        assertThat(call(GET, "/sdk/stream", "nope", null)).hasStatus(401);
        assertThat(call(POST, "/api/environments/nowhere/sdk-key", ADMIN, null)).hasStatus(404);
        var rotated = call(POST, "/api/environments/sandbox/sdk-key", ADMIN, null);
        assertThat(rotated).hasStatusOk().bodyJson().extractingPath("$.sdkKey").asString().startsWith("sandbox-");
        assertThat(call(GET, "/sdk/ruleset", "sandbox-key", null)).hasStatus(401);
        store.setSdkKey("sandbox", "sandbox-key");
    }
}
