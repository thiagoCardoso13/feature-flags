package com.thiago.flags;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import org.junit.jupiter.api.Test;

class ApiIT extends IntegrationTest {
    private static final String FLAGS = "/api/environments/sandbox/flags";

    private static String update(int rollout, long version) {
        return "{\"enabled\":true,\"rollout\":%d,\"version\":%d,\"rules\":[{\"attribute\":\"country\",\"operator\":\"IN\",\"values\":[\"ES\"],\"rollout\":10000}]}"
                .formatted(rollout, version);
    }

    @Test
    void aFlagFromCreationToDeletion() {
        assertThat(call(POST, "/api/flags", ADMIN, "{\"key\":\"api-flag\",\"description\":\"d\"}")).hasStatus(201);
        assertThat(call(POST, "/api/flags", ADMIN, "{\"key\":\"api-flag\",\"description\":\"d\"}")).hasStatus(409);
        assertThat(call(PUT, FLAGS + "/api-flag", ADMIN, update(100, 1))).hasStatusOk()
                .bodyJson().extractingPath("$.version").isEqualTo(2);
        assertThat(call(PUT, FLAGS + "/api-flag", ADMIN, update(200, 1))).hasStatus(409);
        assertThat(call(POST, "/api/environments/sandbox/evaluate", ADMIN,
                "{\"flag\":\"api-flag\",\"user\":\"u1\",\"attributes\":{\"country\":\"ES\"}}")).hasStatusOk()
                .bodyJson().extractingPath("$.reason").isEqualTo("RULE");
        assertThat(store.flag("production", "api-flag").enabled()).as("environments are independent").isFalse();
        assertThat(call(GET, "/api/environments/sandbox/audit", ADMIN, null))
                .bodyJson().extractingPath("$[0].after.rollout").isEqualTo(100);
        assertThat(call(GET, FLAGS, ADMIN, null)).hasStatusOk();
        assertThat(call(DELETE, "/api/flags/api-flag", ADMIN, null)).hasStatus(204);
        assertThat(call(DELETE, "/api/flags/api-flag", ADMIN, null)).hasStatus(404);
    }

    @Test
    void invalidRequestsAreRejected() {
        String key = newFlag();
        assertThat(call(POST, "/api/flags", ADMIN, "{\"key\":\"Not Valid\",\"description\":\"d\"}")).hasStatus(400);
        assertThat(call(POST, "/api/flags", ADMIN, "{\"key\":\"ok\"}")).hasStatus(400);
        assertThat(call(PUT, FLAGS + "/" + key, ADMIN, update(10_001, 1))).hasStatus(400);
        for (String rules : new String[] {
                "null",
                "[{\"operator\":\"IN\",\"values\":[\"a\"],\"rollout\":1}]",
                "[{\"attribute\":\"a\",\"operator\":\"IN\",\"values\":[],\"rollout\":1}]",
                "[{\"attribute\":\"a\",\"operator\":\"LIKE\",\"values\":[\"a\"],\"rollout\":1}]"}) {
            assertThat(call(PUT, FLAGS + "/" + key, ADMIN,
                    "{\"enabled\":true,\"rollout\":0,\"version\":1,\"rules\":" + rules + "}")).hasStatus(400);
        }
        assertThat(call(PUT, FLAGS + "/nothing", ADMIN, update(1, 1))).hasStatus(404);
        assertThat(call(PUT, "/api/environments/nowhere/flags/" + key, ADMIN, update(1, 1))).hasStatus(404);
        assertThat(call(GET, "/api/environments/nowhere/flags", ADMIN, null)).hasStatus(404);
        assertThat(call(POST, "/api/environments/sandbox/evaluate", ADMIN, "{\"flag\":\"nothing\",\"user\":\"u\"}"))
                .hasStatus(404);
        assertThat(call(POST, "/api/environments/sandbox/evaluate", ADMIN, "{\"flag\":\"x\",\"user\":\" \"}"))
                .hasStatus(400);
        assertThat(store.flag("sandbox", key).version()).as("nothing was saved").isEqualTo(1);
    }

    @Test
    void withoutThePublicDemoEverythingNeedsTheToken() {
        String key = newFlag();
        assertThat(call(GET, FLAGS, null, null)).hasStatus(401);
        assertThat(call(GET, FLAGS, "wrong", null)).hasStatus(401);
        assertThat(call(PUT, FLAGS + "/" + key, null, update(1, 1))).hasStatus(401);
        assertThat(call(POST, "/api/flags", null, "{\"key\":\"x\",\"description\":\"d\"}")).hasStatus(401);
        assertThat(call(GET, "/api/info", null, null)).bodyJson().extractingPath("$.admin").isEqualTo(false);
        assertThat(call(GET, "/api/environments", ADMIN, null)).bodyJson().extractingPath("$.length()").isEqualTo(2);
        assertThat(call(GET, "/api/flags/" + key + "/buckets?count=5", ADMIN, null))
                .bodyJson().extractingPath("$.length()").isEqualTo(5);
        assertThat(call(GET, "/health", null, null)).hasStatusOk();
    }
}
