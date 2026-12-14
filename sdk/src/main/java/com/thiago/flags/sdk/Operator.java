package com.thiago.flags.sdk;

import java.util.List;

/** How a rule compares a user attribute with its values. */
public enum Operator {
    IN, NOT_IN, STARTS_WITH, ENDS_WITH, CONTAINS;

    /** A missing attribute never matches, not even {@link #NOT_IN}. */
    boolean matches(String actual, List<String> values) {
        if (actual == null) {
            return false;
        }
        return switch (this) {
            case IN -> values.contains(actual);
            case NOT_IN -> !values.contains(actual);
            case STARTS_WITH -> values.stream().anyMatch(actual::startsWith);
            case ENDS_WITH -> values.stream().anyMatch(actual::endsWith);
            case CONTAINS -> values.stream().anyMatch(actual::contains);
        };
    }
}
