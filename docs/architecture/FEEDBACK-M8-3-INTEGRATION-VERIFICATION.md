# M8.3 — PostgreSQL integration verification

## Purpose

M8.3 tightens the persistence test boundary before adding staff workflows or moderation APIs. The PostgreSQL adapter tests must exercise the complete released schema, not a convenient subset of migrations.

## Migration-chain rule

The outbox integration test now resets its isolated Testcontainers schema and discovers every `V<number>__*.sql` migration in `feedback-postgres-adapter/src/main/resources/db/migration`. Files are applied in numeric version order. This prevents a test from passing against V1/V2/V4 while a later migration introduces a broken dependency or incompatible schema.

Migrations remain append-only. Do not edit released migration files to make tests pass.

## Required integration matrix

| Boundary | Required evidence |
|---|---|
| Schema | All V1–V8 migrations apply to a clean PostgreSQL database in order |
| Tenant isolation | Cross-tenant reads and writes are rejected or return no result |
| Submission idempotency | Same tenant/key replay does not create a second aggregate or outbox event |
| Lifecycle idempotency | Same key and request fingerprint replays stored result; changed fingerprint is rejected |
| Concurrency | Stale optimistic update cannot overwrite the winning transaction |
| Atomicity | Forced outbox failure rolls back aggregate and idempotency writes |
| Outbox | Lease claim, expiry recovery, retry and dead-letter transitions are verified |
| Privacy | Outbox payloads exclude feedback body, respondent answers, bearer tokens and unnecessary PII |
| Runtime | Quarkus 4 host composition supplies Survey and authorization ports and boots successfully |

## CI execution requirements

- Run PostgreSQL Testcontainers tests with Docker available; tests annotated `disabledWithoutDocker = true` must not silently count as passing in the required integration job.
- Capture the Maven reactor result, Quarkus augmentation result, and Testcontainers result separately.
- The complete host checkout is required because this capability inherits `numou-framework` through `../core/framework/pom.xml` and consumes Survey contracts from that reactor.
- Do not claim the Quarkus 4 migration is verified until the host reactor and integration matrix pass.

## Current status

The outbox test now applies the complete migration chain rather than a hand-selected V1/V2/V4 subset. This is a test-coverage improvement only. No Maven build, Docker/Testcontainers run, host application boot, or CI execution is claimed by this change.
