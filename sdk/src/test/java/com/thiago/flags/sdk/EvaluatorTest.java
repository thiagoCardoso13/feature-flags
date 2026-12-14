package com.thiago.flags.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class EvaluatorTest {
    private static Flag flag(int rollout, Rule... rules) {
        return new Flag("new-checkout", true, rollout, List.of(rules));
    }

    private static long enabled(Flag flag, int users) {
        return IntStream.range(0, users)
                .filter(i -> Evaluator.evaluate(flag, User.of("user-" + i)).value())
                .count();
    }

    @Test
    void bucketsAreStable() {
        // Pinned values: changing the hash would reshuffle every rollout in production.
        assertEquals(Evaluator.bucket("new-checkout", "user-1"), Evaluator.bucket("new-checkout", "user-1"));
        assertEquals(List.of(2648, 4719),
                List.of(Evaluator.bucket("new-checkout", "user-1"), Evaluator.bucket("dark-mode", "user-1")));
    }

    @Test
    void rolloutIsCloseToThePercentageAsked() {
        for (int percent : new int[] {1, 10, 50, 90}) {
            double actual = enabled(flag(percent * 100), 100_000) / 1000.0;
            assertEquals(percent, actual, 0.5, percent + "% rollout");
        }
        assertEquals(0, enabled(flag(0), 10_000));
        assertEquals(10_000, enabled(flag(10_000), 10_000));
    }

    @Test
    void raisingARolloutNeverRemovesAUser() {
        for (int i = 0; i < 2_000; i++) {
            User user = User.of("user-" + i);
            boolean had = false;
            for (int rollout = 0; rollout <= 10_000; rollout += 500) {
                boolean has = Evaluator.evaluate(flag(rollout), user).value();
                assertTrue(has || !had, "lost the feature at " + rollout);
                had = has;
            }
        }
    }

    @Test
    void differentFlagsPickDifferentUsers() {
        long both = IntStream.range(0, 100_000)
                .mapToObj(i -> "user-" + i)
                .filter(key -> Evaluator.bucket("a", key) < 1000 && Evaluator.bucket("b", key) < 1000)
                .count();
        assertEquals(1.0, both / 1000.0, 0.2, "two independent 10% rollouts overlap in about 1%");
    }

    @Test
    void aDisabledFlagIgnoresRulesAndRollout() {
        Flag off = new Flag("x", false, 10_000, List.of(new Rule("a", Operator.IN, List.of("1"), 10_000)));
        Evaluation result = Evaluator.evaluate(off, User.of("u").with("a", "1"));
        assertFalse(result.value());
        assertEquals(Evaluation.Reason.OFF, result.reason());
    }

    @Test
    void theFirstMatchingRuleWins() {
        Flag flag = flag(0,
                new Rule("country", Operator.IN, List.of("ES"), 10_000),
                new Rule("email", Operator.ENDS_WITH, List.of("@example.com"), 0));
        User spaniard = User.of("u").with("country", "ES").with("email", "a@example.com");
        assertEquals(new Evaluation(true, Evaluation.Reason.RULE, 0, Evaluator.bucket("new-checkout", "u")),
                Evaluator.evaluate(flag, spaniard));
        assertEquals(1, Evaluator.evaluate(flag, User.of("u").with("email", "a@example.com")).rule());
        assertEquals(Evaluation.Reason.DEFAULT, Evaluator.evaluate(flag, User.of("u")).reason());
    }

    @Test
    void operators() {
        List<String> values = List.of("abc", "xyz");
        assertTrue(Operator.IN.matches("abc", values));
        assertFalse(Operator.IN.matches("ab", values));
        assertTrue(Operator.NOT_IN.matches("ab", values));
        assertFalse(Operator.NOT_IN.matches(null, values));
        assertTrue(Operator.STARTS_WITH.matches("abcd", values));
        assertTrue(Operator.ENDS_WITH.matches("wxyz", values));
        assertTrue(Operator.CONTAINS.matches("-abc-", values));
        assertFalse(Operator.CONTAINS.matches("a-b-c", values));
    }
}
