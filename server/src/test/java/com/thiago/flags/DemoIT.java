package com.thiago.flags;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PUT;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "flags.public-demo=true")
class DemoIT extends IntegrationTest {

    @Autowired Setup setup;

    @Test
    void visitorsMayPlayInTheSandboxOnlyAndItResets() {
        var seeded = store.flag("sandbox", "new-checkout");
        String off = "{\"enabled\":false,\"rollout\":0,\"rules\":[],\"version\":%d}";

        assertThat(call(GET, "/api/environments/production/flags", null, null)).hasStatusOk();
        assertThat(call(PUT, "/api/environments/sandbox/flags/new-checkout", null, off.formatted(seeded.version())))
                .hasStatusOk();
        assertThat(store.audit("sandbox").getFirst().actor()).isEqualTo("visitor");
        assertThat(call(PUT, "/api/environments/production/flags/new-checkout", null,
                off.formatted(store.flag("production", "new-checkout").version()))).hasStatus(401);
        assertThat(call(org.springframework.http.HttpMethod.DELETE, "/api/flags/new-checkout", null, null))
                .hasStatus(401);

        setup.resetSandbox();

        var restored = store.flag("sandbox", "new-checkout");
        assertThat(restored.enabled()).isTrue();
        assertThat(restored.rollout()).isEqualTo(seeded.rollout());
        assertThat(restored.rules()).isEqualTo(seeded.rules());
        assertThat(store.audit("sandbox")).noneMatch(e -> "sandbox".equals(e.environment()));
    }
}
