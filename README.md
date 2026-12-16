# Feature flags

Turn a feature on for a percentage of users and switch it off in milliseconds, without a deploy.
A service (API and dashboard) and a Java SDK.

**[Try the live dashboard](https://feature-flags-fdxb.onrender.com)**: change anything in the sandbox, it
resets every hour. The free instance sleeps, so the first load can take about a minute.

[![CI](https://github.com/thiagoCardoso13/feature-flags/actions/workflows/ci.yml/badge.svg)](https://github.com/thiagoCardoso13/feature-flags/actions/workflows/ci.yml)

![Raising a rollout in the dashboard](docs/demo.gif)

## Using the SDK

```xml
<repository><id>jitpack.io</id><url>https://jitpack.io</url></repository>

<dependency>
  <groupId>com.github.thiagoCardoso13</groupId>
  <artifactId>feature-flags</artifactId>
  <version>v1.0.1</version>
</dependency>
```

```java
try (var flags = FlagsClient.builder("http://localhost:8080", sdkKey).build()) {
    var user = User.of(userId).with("country", "ES");
    if (flags.isEnabled("new-checkout", user, false)) { // false if the flag cannot be read
        // new code path
    }
}
```

Java 17 or later. `isEnabled` never does I/O: the client holds the ruleset in memory.

## How it works

```
 dashboard ──HTTP──▶ service ──▶ PostgreSQL
                        ▲            │ NOTIFY on commit
                        │            ▼
 your app (SDK) ◀──server-sent events: "version 42"
        └────────GET /sdk/ruleset (ETag)────────▶
```

- **One evaluator.** The dashboard's "try a user" runs the same class as the SDK.
- **Sticky rollouts.** A user's bucket is SHA-256 of flag key and user key. Raising a rollout from
  10% to 20% keeps everyone who already had the feature. Each flag picks different users.
- **No lost edits.** Saving requires the version that was read; a stale save gets `409 Conflict`.
- **Several instances.** Changes travel through PostgreSQL `LISTEN/NOTIFY`, inside the transaction.
- **Server down.** The SDK keeps its last ruleset; before the first one, your fallback is used.

The decisions and what each one costs are in [docs/PLAN.md](docs/PLAN.md).

## Measurements

| What | Result |
|---|---|
| Change saved until the SDK has it (500 changes) | p50 4.2 ms, p99 6.7 ms |
| One evaluation, one targeting rule, one thread | about 0.1 µs |
| 25% rollout over 10 000 users | 25.28% |

Measured on a 10-core Apple Silicon laptop with client, service and database on the same machine, so
there is no real network in the propagation time. Raw numbers in [docs/report.json](docs/report.json).
Reproduce with `./mvnw verify -Dmeasure=true`.

## Run it

```bash
docker compose --profile app up --build
```

Open http://localhost:8080 (set `APP_PORT` if it is taken). This starts the public demo mode, where
the sandbox can be edited without a token. The keys in `compose.yaml` are for local use only.

| Variable | Meaning |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL connection |
| `ADMIN_TOKEN` | Required to change anything. Without it, the management API is closed |
| `PUBLIC_DEMO` | `true` lets anyone read and edit the sandbox. Off by default |
| `SDK_KEY_PRODUCTION`, `SDK_KEY_SANDBOX` | Fixed SDK keys; or generate them with `POST /api/environments/{env}/sdk-key` |

## API

| Request | Who |
|---|---|
| `GET /sdk/ruleset`, `GET /sdk/stream` | SDK key |
| `GET /api/environments/{env}/flags`, `.../audit` | admin, or anyone in the demo |
| `PUT /api/environments/{env}/flags/{key}` | admin, or anyone on the demo sandbox |
| `POST /api/flags`, `DELETE /api/flags/{key}` | admin |
| `POST /api/environments/{env}/evaluate` | admin, or anyone in the demo |

## Development

Java 21, Spring Boot, PostgreSQL, React and TypeScript.

```bash
./mvnw verify              # SDK and server tests (needs Docker), 90% coverage required
cd web && npm ci && npm test
```

For live reload, start the database with `docker compose up -d`, run the server with
`./mvnw install -DskipTests && ./mvnw -f server/pom.xml spring-boot:run`, then `npm run dev` in `web`.

## Limits

No user accounts or roles (one admin token), boolean flags only, no rate limiting, and an SDK key
reveals the targeting rules of its environment, so keep it on the server side.
