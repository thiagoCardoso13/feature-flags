package com.thiago.flags.sdk;

import java.util.List;

/**
 * One flag as configured in one environment.
 *
 * @param rollout share of users who get it when no rule matches, in basis points
 */
public record Flag(String key, boolean enabled, int rollout, List<Rule> rules) {
    public Flag {
        rules = rules == null ? List.of() : List.copyOf(rules);
    }
}
