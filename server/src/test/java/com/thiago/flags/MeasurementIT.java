package com.thiago.flags;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiago.flags.sdk.FlagsClient;
import com.thiago.flags.sdk.Operator;
import com.thiago.flags.sdk.Rule;
import com.thiago.flags.sdk.User;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;

/** Writes docs/report.json. Run with: ./mvnw verify -Dmeasure=true */
@EnabledIfSystemProperty(named = "measure", matches = "true")
class MeasurementIT extends IntegrationTest {
    private static final int CHANGES = 500;
    private static final int EVALUATIONS = 2_000_000;

    @Autowired ChangeStream changes;

    @Test
    void measure() throws IOException, InterruptedException {
        String key = newFlag();
        try (var client = FlagsClient.builder(url(), "prod-key").pollInterval(Duration.ofHours(1)).build()) {
            while (changes.subscriberCount() == 0) {
                Thread.sleep(5);
            }
            double[] millis = new double[CHANGES];
            for (int i = -50; i < CHANGES; i++) { // the first 50 are warm-up
                long version = store.flag("production", key).version();
                long start = System.nanoTime();
                store.update("production", key, on(Math.floorMod(i, 10_000)), version, "measure");
                long wanted = store.environments().getFirst().version();
                while (client.version() < wanted) {
                    assertThat(System.nanoTime() - start).isLessThan(5_000_000_000L);
                    Thread.onSpinWait();
                }
                if (i >= 0) {
                    millis[i] = (System.nanoTime() - start) / 1e6;
                }
            }
            Arrays.sort(millis);

            set("production", key, new FlagStore.Config(true, 2_500,
                    List.of(new Rule("email", Operator.ENDS_WITH, List.of("@acme.test"), 10_000))));
            long target = store.environments().getFirst().version();
            while (client.version() < target) {
                Thread.sleep(5);
            }
            User[] users = new User[10_000];
            for (int i = 0; i < users.length; i++) {
                users[i] = User.of("user-" + i).with("email", "user" + i + "@example.com");
            }
            int enabled = 0;
            double nanos = 0;
            for (int round = 0; round < 2; round++) { // keeps the second, warmed up
                enabled = 0;
                long start = System.nanoTime();
                for (int i = 0; i < EVALUATIONS; i++) {
                    enabled += client.isEnabled(key, users[i % users.length], false) ? 1 : 0;
                }
                nanos = (System.nanoTime() - start) / (double) EVALUATIONS;
            }

            Files.writeString(Path.of("../docs/report.json"), String.format(Locale.ROOT, """
                    {
                      "date": "%s",
                      "machine": "%s %s, %d cores, Java %s",
                      "propagationMillis": {"changes": %d, "p50": %.1f, "p95": %.1f, "p99": %.1f, "max": %.1f},
                      "evaluation": {"nanosEach": %.0f, "threads": 1, "rules": 1},
                      "rollout": {"asked": 25.0, "users": %d, "got": %.2f}
                    }
                    """, LocalDate.now(), System.getProperty("os.name"), System.getProperty("os.arch"),
                    Runtime.getRuntime().availableProcessors(), System.getProperty("java.version"), CHANGES,
                    millis[CHANGES / 2], millis[CHANGES * 95 / 100], millis[CHANGES * 99 / 100],
                    millis[CHANGES - 1], nanos, users.length, 100.0 * enabled / EVALUATIONS));
        }
    }
}
