package com.thiago.flags;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ConcurrencyIT extends IntegrationTest {

    @Test
    void onlyOneOfManyEditorsWithTheSameVersionWins() throws Exception {
        String key = newFlag();
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Callable<Boolean>> editors = IntStream.range(0, 16)
                    .<Callable<Boolean>>mapToObj(i -> () -> {
                        try {
                            store.update("production", key, on(i), 1, "editor-" + i);
                            return true;
                        } catch (Failure conflict) {
                            assertThat(conflict.getStatusCode().value()).isEqualTo(409);
                            return false;
                        }
                    })
                    .toList();
            long winners = 0;
            for (var result : pool.invokeAll(editors)) {
                winners += result.get() ? 1 : 0;
            }
            assertThat(winners).isEqualTo(1);
        }
        assertThat(store.flag("production", key).version()).isEqualTo(2);
        assertThat(store.audit("production").stream()
                .filter(e -> e.flagKey().equals(key) && e.action().equals("updated"))).hasSize(1);
    }
}
