package com.thiago.flags.sdk;

import java.util.Map;

/** Everything needed to evaluate the flags of one environment. */
public record Ruleset(long version, Map<String, Flag> flags) {
    public Ruleset {
        flags = flags == null ? Map.of() : Map.copyOf(flags);
    }
}
