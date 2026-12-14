package com.thiago.flags.sdk;

import java.util.List;

/**
 * Users whose attribute matches get this rollout instead of the flag's default.
 *
 * @param rollout share of matching users, in basis points (10000 = 100%)
 */
public record Rule(String attribute, Operator operator, List<String> values, int rollout) {
    public Rule {
        values = values == null ? List.of() : List.copyOf(values);
    }
}
