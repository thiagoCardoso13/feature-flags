package com.thiago.flags;

import com.thiago.flags.sdk.Operator;
import com.thiago.flags.sdk.Rule;
import java.util.List;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Applies the configured SDK keys and, in the public demo, seeds and resets the example flags. */
@Component
class Setup implements ApplicationRunner {
    private record Example(String key, String description, FlagStore.Config config) {
    }

    private static final List<Example> EXAMPLES = List.of(
            new Example("new-checkout", "Redesigned checkout page", new FlagStore.Config(true, 2_500,
                    List.of(new Rule("email", Operator.ENDS_WITH, List.of("@acme.test"), 10_000)))),
            new Example("express-delivery", "Same-day delivery option", new FlagStore.Config(true, 0,
                    List.of(new Rule("country", Operator.IN, List.of("ES", "PT"), 5_000)))),
            new Example("dark-mode", "Dark theme", new FlagStore.Config(true, 10_000, List.of())),
            new Example("recommendations-v2", "New ranking model", new FlagStore.Config(false, 1_000, List.of())));

    private final FlagStore store;
    private final Settings settings;
    private final JdbcClient db;

    Setup(FlagStore store, Settings settings, JdbcClient db) {
        this.store = store;
        this.settings = settings;
        this.db = db;
    }

    @Override
    public void run(ApplicationArguments args) {
        Map<String, String> keys = settings.sdkKeys() == null ? Map.of() : settings.sdkKeys();
        keys.forEach((environment, key) -> {
            if (!key.isBlank()) {
                store.setSdkKey(environment, key);
            }
        });
        if (settings.publicDemo()) {
            boolean empty = db.sql("SELECT count(*) FROM flags").query(Long.class).single() == 0;
            if (empty) {
                EXAMPLES.forEach(e -> store.create(e.key(), e.description(), "setup"));
                EXAMPLES.forEach(e -> apply("production", e));
            }
            resetSandbox();
        }
    }

    /** Puts back the example flags that visitors may have changed. */
    @Scheduled(initialDelay = 3_600_000, fixedRate = 3_600_000)
    void resetSandbox() {
        if (!settings.publicDemo()) {
            return;
        }
        EXAMPLES.forEach(e -> apply(Access.SANDBOX, e));
        store.clearAudit(Access.SANDBOX);
    }

    private void apply(String environment, Example example) {
        store.flags(environment).stream()
                .filter(flag -> flag.key().equals(example.key()))
                .filter(flag -> !new FlagStore.Config(flag.enabled(), flag.rollout(), flag.rules())
                        .equals(example.config()))
                .forEach(flag -> store.update(environment, flag.key(), example.config(), flag.version(), "setup"));
    }
}
