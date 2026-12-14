package com.thiago.flags;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Who may do what with the management API. */
@Component
class Access {
    static final String SANDBOX = "sandbox";

    private final Settings settings;

    Access(Settings settings) {
        this.settings = settings;
    }

    static Optional<String> bearer(String authorization) {
        return authorization != null && authorization.startsWith("Bearer ")
                ? Optional.of(authorization.substring("Bearer ".length()).trim())
                : Optional.empty();
    }

    boolean isAdmin(String authorization) {
        String token = settings.adminToken();
        return token != null && !token.isBlank() && bearer(authorization)
                .map(given -> MessageDigest.isEqual(
                        given.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8)))
                .orElse(false);
    }

    void requireRead(String authorization) {
        if (!settings.publicDemo()) {
            requireAdmin(authorization);
        }
    }

    void requireAdmin(String authorization) {
        if (!isAdmin(authorization)) {
            throw new Failure(HttpStatus.UNAUTHORIZED, "the admin token is required");
        }
    }

    /** Returns who is changing the environment, for the audit log. */
    String requireWrite(String environment, String authorization) {
        if (isAdmin(authorization)) {
            return "admin";
        }
        if (settings.publicDemo() && SANDBOX.equals(environment)) {
            return "visitor";
        }
        requireAdmin(authorization);
        throw new IllegalStateException("unreachable");
    }
}
