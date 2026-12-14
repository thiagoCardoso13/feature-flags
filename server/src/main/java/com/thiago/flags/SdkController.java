package com.thiago.flags;

import com.thiago.flags.sdk.Ruleset;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** What the SDK talks to. The SDK key decides which environment it sees. */
@RestController
@RequestMapping("/sdk")
class SdkController {
    private final FlagStore store;
    private final ChangeStream changes;

    SdkController(FlagStore store, ChangeStream changes) {
        this.store = store;
        this.changes = changes;
    }

    @GetMapping("/ruleset")
    ResponseEntity<Ruleset> ruleset(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            WebRequest request) {
        String environment = environment(authorization);
        Ruleset ruleset = store.ruleset(environment);
        String etag = "\"" + environment + "-" + ruleset.version() + "\"";
        if (request.checkNotModified(etag)) {
            return null;
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(CacheControl.noCache()).body(ruleset);
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return changes.subscribe(environment(authorization));
    }

    private String environment(String authorization) {
        return Access.bearer(authorization)
                .flatMap(store::environmentFor)
                .orElseThrow(() -> new Failure(HttpStatus.UNAUTHORIZED, "a valid SDK key is required"));
    }
}
