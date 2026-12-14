package com.thiago.flags.sdk;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Pure evaluation logic, shared by the SDK and the server so they cannot disagree. */
public final class Evaluator {
    public static final int BUCKETS = 10_000;

    private Evaluator() {
    }

    public static Evaluation evaluate(Flag flag, User user) {
        if (!flag.enabled()) {
            return new Evaluation(false, Evaluation.Reason.OFF, null, null);
        }
        int bucket = bucket(flag.key(), user.key());
        for (int i = 0; i < flag.rules().size(); i++) {
            Rule rule = flag.rules().get(i);
            if (rule.operator().matches(user.attributes().get(rule.attribute()), rule.values())) {
                return new Evaluation(bucket < rule.rollout(), Evaluation.Reason.RULE, i, bucket);
            }
        }
        return new Evaluation(bucket < flag.rollout(), Evaluation.Reason.DEFAULT, null, bucket);
    }

    /**
     * A user's fixed position for a flag. Raising a rollout only moves the threshold, so nobody who
     * already had the feature loses it. The flag key is part of the hash so that the same users are
     * not always the first ones to get every new feature.
     */
    public static int bucket(String flagKey, String userKey) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((flagKey + ':' + userKey).getBytes(StandardCharsets.UTF_8));
            return (int) Long.remainderUnsigned(ByteBuffer.wrap(hash).getLong(), BUCKETS);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
