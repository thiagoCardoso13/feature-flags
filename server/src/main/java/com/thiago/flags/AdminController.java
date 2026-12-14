package com.thiago.flags;

import com.thiago.flags.sdk.Evaluation;
import com.thiago.flags.sdk.Evaluator;
import com.thiago.flags.sdk.Rule;
import com.thiago.flags.sdk.User;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** What the dashboard talks to. */
@RestController
@RequestMapping("/api")
class AdminController {
    private static final String AUTH = HttpHeaders.AUTHORIZATION;

    record Info(boolean publicDemo, boolean admin) {
    }

    record NewFlag(String key, String description) {
    }

    record Update(boolean enabled, int rollout, List<Rule> rules, long version) {
    }

    record Question(String flag, String user, Map<String, String> attributes) {
    }

    private final FlagStore store;
    private final Access access;
    private final Settings settings;

    AdminController(FlagStore store, Access access, Settings settings) {
        this.store = store;
        this.access = access;
        this.settings = settings;
    }

    @GetMapping("/info")
    Info info(@RequestHeader(name = AUTH, required = false) String authorization) {
        return new Info(settings.publicDemo(), access.isAdmin(authorization));
    }

    @GetMapping("/environments")
    List<FlagStore.Environment> environments(@RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireRead(authorization);
        return store.environments();
    }

    @GetMapping("/environments/{environment}/flags")
    List<FlagStore.FlagView> flags(@PathVariable String environment,
            @RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireRead(authorization);
        return store.flags(environment);
    }

    @PutMapping("/environments/{environment}/flags/{key}")
    FlagStore.FlagView update(@PathVariable String environment, @PathVariable String key,
            @RequestBody Update update, @RequestHeader(name = AUTH, required = false) String authorization) {
        String actor = access.requireWrite(environment, authorization);
        var config = new FlagStore.Config(update.enabled(), update.rollout(), update.rules());
        return store.update(environment, key, config, update.version(), actor);
    }

    @PostMapping("/flags")
    @ResponseStatus(HttpStatus.CREATED)
    void create(@RequestBody NewFlag flag, @RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireAdmin(authorization);
        store.create(flag.key(), flag.description(), "admin");
    }

    @DeleteMapping("/flags/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String key, @RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireAdmin(authorization);
        store.delete(key, "admin");
    }

    @PostMapping("/environments/{environment}/sdk-key")
    Map<String, String> rotate(@PathVariable String environment,
            @RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireAdmin(authorization);
        return Map.of("sdkKey", store.rotateSdkKey(environment));
    }

    @GetMapping("/environments/{environment}/audit")
    List<FlagStore.AuditEntry> audit(@PathVariable String environment,
            @RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireRead(authorization);
        return store.audit(environment);
    }

    /** Evaluates with the same code the SDK runs. */
    @PostMapping("/environments/{environment}/evaluate")
    Evaluation evaluate(@PathVariable String environment, @RequestBody Question question,
            @RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireRead(authorization);
        if (question.flag() == null || question.user() == null || question.user().isBlank()) {
            throw Failure.invalid("flag and user are required");
        }
        var flag = store.ruleset(environment).flags().get(question.flag());
        if (flag == null) {
            throw Failure.notFound("no flag called " + question.flag());
        }
        return Evaluator.evaluate(flag, new User(question.user(), question.attributes()));
    }

    /** Buckets of sample users "user-1" onwards, so the dashboard can draw who a rollout reaches. */
    @GetMapping("/flags/{key}/buckets")
    List<Integer> buckets(@PathVariable String key, @RequestParam(defaultValue = "400") int count,
            @RequestHeader(name = AUTH, required = false) String authorization) {
        access.requireRead(authorization);
        return IntStream.rangeClosed(1, Math.clamp(count, 1, 2_000))
                .mapToObj(i -> Evaluator.bucket(key, "user-" + i))
                .toList();
    }
}
