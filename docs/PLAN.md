# Plan: feature flag service

## Goal
Turn a feature on for a percentage of users and switch it off in seconds, without a deploy.
An API, a Java SDK and a dashboard.

## Scope
- Boolean flags, configured per environment (production, sandbox).
- Targeting rules on user attributes, then a percentage rollout.
- Java 17+ SDK that evaluates in-process. Java 21, Spring Boot and PostgreSQL on the server.
- React dashboard served by the same application. One Docker image.

## Decisions
| Topic | Decision | Price paid |
|---|---|---|
| Where flags are evaluated | In the SDK, from a downloaded ruleset | Rules are visible to whoever holds an SDK key |
| Same answer everywhere | The server uses the SDK's own evaluator | The server depends on the SDK module |
| Percentage rollout | SHA-256 of flag key and user key, 10 000 buckets | A hash on every evaluation |
| Propagating changes | Server-sent events plus polling with ETag | One open connection per client |
| Several server instances | PostgreSQL LISTEN/NOTIFY | One dedicated database connection |
| Concurrent edits | Version number on each flag configuration | The second writer has to reload |
| Server unreachable | The SDK keeps the last ruleset it received | It can be stale |
| Public demo | Anyone may edit the sandbox, which resets every hour | Off by default, needs its own switch |

## Proof
- Unit tests of the evaluator: distribution, stickiness, raising a rollout never removes a user.
- Integration tests on a real PostgreSQL: concurrent edits, audit, SDK against a running server.
- Measurements: evaluation cost and time from a change to the SDK seeing it.

## Publishing
GitHub, the SDK through JitPack, the service on Render with PostgreSQL on Neon.

## Out of scope
User accounts and roles, non-boolean variations, experiments and metrics, SDKs in other languages.
