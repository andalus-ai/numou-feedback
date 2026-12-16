# M8.4 — Host-reactor CI preflight

## Purpose

Feedback is not a self-contained Maven checkout. Its root POM inherits
`tech.kayys.numou:numou-framework:0.1.0-SNAPSHOT` through the sibling path
`../core/framework/pom.xml`, and the runtime module composes Survey application
contracts. A capability-only checkout cannot prove host compatibility.

This milestone adds a fail-closed preflight entry point for the environment that
owns the complete Numou workspace. It deliberately does not add a repository-local
GitHub Actions workflow that would pretend this checkout contains its parent or
Survey reactor.

## Required workspace

Set `NUMOU_WORKSPACE_ROOT` to the directory containing:

- `core/framework/pom.xml` — the actual `numou-framework` parent checkout;
- this `numou-feedback` checkout;
- the host's Survey application artifact/source and any other sibling modules
  required by the configured Maven reactor or snapshot repository.

The script validates the parent path, Java 21+, Maven availability and a working
Docker daemon before running the Feedback Maven reactor. It fails rather than
silently skipping PostgreSQL Testcontainers tests when Docker is unavailable.

## Run

From the complete workspace:

```bash
NUMOU_WORKSPACE_ROOT="$PWD" bash numou-feedback/scripts/verify-host-reactor.sh
```

Or from any directory:

```bash
NUMOU_WORKSPACE_ROOT=/path/to/numou-workspace \
  bash /path/to/numou-feedback/scripts/verify-host-reactor.sh
```

The command runs:

```bash
mvn -B -ntp -f <feedback-checkout>/pom.xml -DskipTests=false verify
```

The Maven invocation still requires Survey dependencies to be available from the
host reactor or the configured snapshot repository. The script does not fabricate
a checkout URL, install artifacts, or alter the host reactor's module list.

## CI ownership and acceptance

The authoritative CI workflow belongs in the repository that owns
`core/framework/pom.xml` and the complete reactor. That workflow should:

1. check out the framework, Feedback and Survey source at compatible revisions;
2. provision Java 21 or newer and Maven;
3. provision Docker for PostgreSQL Testcontainers;
4. run this script (or the equivalent reactor command) with tests enabled;
5. fail if required Testcontainers tests are skipped;
6. publish test reports and record the exact source SHAs used.

Do not mark Quarkus 4 migration complete until that host CI passes, including
Quarkus augmentation, Jackson 3 compilation, PostgreSQL V1–V8 migration tests,
tenant/idempotency/concurrency/outbox checks, and CDI composition for Survey and
host authorization ports.

## Verification status

This document and preflight script define the contract; they do not claim that
the command was executed here. No Maven, Docker, Testcontainers, or host runtime
verification is represented by this change.
