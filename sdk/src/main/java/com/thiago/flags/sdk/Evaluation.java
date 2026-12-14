package com.thiago.flags.sdk;

/**
 * An answer and why it was given.
 *
 * @param rule   index of the rule that matched, or null
 * @param bucket the user's position for this flag (0 to 9999), or null if it did not matter
 */
public record Evaluation(boolean value, Reason reason, Integer rule, Integer bucket) {
    public enum Reason { OFF, RULE, DEFAULT, NOT_FOUND }
}
