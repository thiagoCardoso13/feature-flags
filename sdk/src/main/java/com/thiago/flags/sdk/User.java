package com.thiago.flags.sdk;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Who a flag is being evaluated for. The key must be stable: it decides which side of a
 * percentage rollout the user falls on.
 */
public record User(String key, Map<String, String> attributes) {
    public User {
        Objects.requireNonNull(key, "key");
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }

    public static User of(String key) {
        return new User(key, Map.of());
    }

    public User with(String attribute, String value) {
        var copy = new HashMap<>(attributes);
        copy.put(attribute, value);
        return new User(key, copy);
    }
}
