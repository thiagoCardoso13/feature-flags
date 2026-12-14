package com.thiago.flags;

import com.thiago.flags.sdk.Flag;
import com.thiago.flags.sdk.Rule;
import com.thiago.flags.sdk.Ruleset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Flags, their configuration per environment and the audit log. Every change bumps the environment's
 * version and notifies listeners in the same transaction, so nobody hears of a change before it is
 * committed.
 */
@Repository
public class FlagStore {
    static final String CHANNEL = "flags_changed";
    private static final Pattern FLAG_KEY = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    public record Config(boolean enabled, int rollout, List<Rule> rules) {
    }

    public record FlagView(String key, String description, boolean enabled, int rollout, List<Rule> rules,
            long version) {
    }

    public record Environment(String key, long version) {
    }

    public record AuditEntry(long id, Instant at, String actor, String action, String environment, String flagKey,
            JsonNode before, JsonNode after) {
    }

    private final JdbcClient db;
    private final JsonMapper json;

    FlagStore(JdbcClient db, JsonMapper json) {
        this.db = db;
        this.json = json;
    }

    public List<Environment> environments() {
        return db.sql("SELECT key, version FROM environments ORDER BY key")
                .query((rs, n) -> new Environment(rs.getString("key"), rs.getLong("version")))
                .list();
    }

    public List<FlagView> flags(String environment) {
        requireEnvironment(environment);
        return db.sql("""
                SELECT f.key, f.description, c.enabled, c.rollout, c.rules, c.version
                FROM flags f JOIN flag_configs c ON c.flag_key = f.key
                WHERE c.environment = ? ORDER BY f.key""")
                .param(environment).query(this::view).list();
    }

    public FlagView flag(String environment, String key) {
        requireEnvironment(environment);
        return find(environment, key).orElseThrow(() -> Failure.notFound("no flag called " + key));
    }

    /** One statement, so the version and the flags come from the same snapshot. */
    public Ruleset ruleset(String environment) {
        var flags = new LinkedHashMap<String, Flag>();
        long[] version = {-1};
        db.sql("""
                SELECT e.version AS env_version, c.flag_key, c.enabled, c.rollout, c.rules
                FROM environments e LEFT JOIN flag_configs c ON c.environment = e.key
                WHERE e.key = ?""")
                .param(environment)
                .query(rs -> {
                    version[0] = rs.getLong("env_version");
                    String key = rs.getString("flag_key");
                    if (key != null) {
                        flags.put(key, new Flag(key, rs.getBoolean("enabled"), rs.getInt("rollout"),
                                rules(rs.getString("rules"))));
                    }
                });
        if (version[0] < 0) {
            throw Failure.notFound("no environment called " + environment);
        }
        return new Ruleset(version[0], flags);
    }

    /** Creates the flag in every environment, switched off. */
    @Transactional
    public void create(String key, String description, String actor) {
        if (key == null || !FLAG_KEY.matcher(key).matches()) {
            throw Failure.invalid("a key has 1 to 64 lower-case letters, digits or dashes");
        }
        if (description == null || description.length() > 200) {
            throw Failure.invalid("a description of up to 200 characters is required");
        }
        int created = db.sql("INSERT INTO flags (key, description) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(key, description).update();
        if (created == 0) {
            throw new Failure(HttpStatus.CONFLICT, "there is already a flag called " + key);
        }
        db.sql("INSERT INTO flag_configs (environment, flag_key) SELECT key, ? FROM environments")
                .param(key).update();
        changedEverywhere();
        audit(actor, "created", null, key, null, null);
    }

    /**
     * Replaces a flag's configuration, only if nobody changed it since the caller read
     * {@code expectedVersion}.
     */
    @Transactional
    public FlagView update(String environment, String key, Config config, long expectedVersion, String actor) {
        validate(config);
        // Locks the environment row first: versions then grow in commit order, without deadlocks.
        changed(environment);
        FlagView before = flag(environment, key);
        int updated = db.sql("""
                UPDATE flag_configs SET enabled = ?, rollout = ?, rules = ?::jsonb, version = version + 1
                WHERE environment = ? AND flag_key = ? AND version = ?""")
                .params(config.enabled(), config.rollout(), write(config.rules()), environment, key, expectedVersion)
                .update();
        if (updated == 0) {
            throw new Failure(HttpStatus.CONFLICT,
                    "the flag is now at version " + before.version() + ", reload before saving");
        }
        FlagView after = flag(environment, key);
        audit(actor, "updated", environment, key, config(before), config(after));
        return after;
    }

    @Transactional
    public void delete(String key, String actor) {
        changedEverywhere();
        if (db.sql("DELETE FROM flags WHERE key = ?").param(key).update() == 0) {
            throw Failure.notFound("no flag called " + key);
        }
        audit(actor, "deleted", null, key, null, null);
    }

    /** Entries for one environment, plus the ones that apply to all of them. */
    public List<AuditEntry> audit(String environment) {
        requireEnvironment(environment);
        return db.sql("""
                SELECT * FROM audit_log WHERE environment = ? OR environment IS NULL
                ORDER BY id DESC LIMIT 50""")
                .param(environment)
                .query((rs, n) -> new AuditEntry(rs.getLong("id"),
                        rs.getObject("at", OffsetDateTime.class).toInstant(), rs.getString("actor"),
                        rs.getString("action"), rs.getString("environment"), rs.getString("flag_key"),
                        tree(rs.getString("before")), tree(rs.getString("after"))))
                .list();
    }

    @Transactional
    public void clearAudit(String environment) {
        db.sql("DELETE FROM audit_log WHERE environment = ?").param(environment).update();
    }

    /** Returns the new key. Only its hash is stored, so this is the one chance to see it. */
    @Transactional
    public String rotateSdkKey(String environment) {
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        String sdkKey = environment + "-" + HexFormat.of().formatHex(random);
        setSdkKey(environment, sdkKey);
        return sdkKey;
    }

    @Transactional
    public void setSdkKey(String environment, String sdkKey) {
        int updated = db.sql("UPDATE environments SET sdk_key_hash = ? WHERE key = ?")
                .params(hash(sdkKey), environment).update();
        if (updated == 0) {
            throw Failure.notFound("no environment called " + environment);
        }
    }

    public Optional<String> environmentFor(String sdkKey) {
        return db.sql("SELECT key FROM environments WHERE sdk_key_hash = ?")
                .param(hash(sdkKey)).query(String.class).optional();
    }

    public void requireEnvironment(String environment) {
        if (db.sql("SELECT count(*) FROM environments WHERE key = ?").param(environment)
                .query(Long.class).single() == 0) {
            throw Failure.notFound("no environment called " + environment);
        }
    }

    private Optional<FlagView> find(String environment, String key) {
        return db.sql("""
                SELECT f.key, f.description, c.enabled, c.rollout, c.rules, c.version
                FROM flags f JOIN flag_configs c ON c.flag_key = f.key
                WHERE c.environment = ? AND f.key = ?""")
                .params(environment, key).query(this::view).optional();
    }

    private FlagView view(ResultSet rs, int row) throws SQLException {
        return new FlagView(rs.getString("key"), rs.getString("description"), rs.getBoolean("enabled"),
                rs.getInt("rollout"), rules(rs.getString("rules")), rs.getLong("version"));
    }

    private static Config config(FlagView flag) {
        return new Config(flag.enabled(), flag.rollout(), flag.rules());
    }

    private static void validate(Config config) {
        checkRollout(config.rollout());
        if (config.rules() == null || config.rules().size() > 20) {
            throw Failure.invalid("rules must be a list of at most 20");
        }
        for (Rule rule : config.rules()) {
            if (rule == null || rule.attribute() == null || rule.attribute().isBlank()
                    || rule.attribute().length() > 64 || rule.operator() == null) {
                throw Failure.invalid("each rule needs an attribute and an operator");
            }
            if (rule.values().isEmpty() || rule.values().size() > 100
                    || rule.values().stream().anyMatch(v -> v.isEmpty() || v.length() > 200)) {
                throw Failure.invalid("each rule needs 1 to 100 values of 1 to 200 characters");
            }
            checkRollout(rule.rollout());
        }
    }

    private static void checkRollout(int rollout) {
        if (rollout < 0 || rollout > 10_000) {
            throw Failure.invalid("a rollout goes from 0 to 10000 basis points");
        }
    }

    private void changed(String environment) {
        if (db.sql("UPDATE environments SET version = version + 1 WHERE key = ?").param(environment).update() == 0) {
            throw Failure.notFound("no environment called " + environment);
        }
        publish(environment);
    }

    private void changedEverywhere() {
        db.sql("UPDATE environments SET version = version + 1").update();
        environments().forEach(e -> publish(e.key()));
    }

    private void publish(String environment) {
        db.sql("SELECT pg_notify(?, ?)").params(CHANNEL, environment).query((rs, n) -> 0).single();
    }

    private void audit(String actor, String action, String environment, String key, Config before, Config after) {
        db.sql("""
                INSERT INTO audit_log (actor, action, environment, flag_key, before, after)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb)""")
                .params(actor, action, environment, key,
                        before == null ? null : write(before), after == null ? null : write(after))
                .update();
    }

    private String write(Object value) {
        return json.writeValueAsString(value);
    }

    private JsonNode tree(String value) {
        return value == null ? null : json.readTree(value);
    }

    private List<Rule> rules(String value) {
        return json.readValue(value, new TypeReference<List<Rule>>() {
        });
    }

    static String hash(String sdkKey) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(sdkKey.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
