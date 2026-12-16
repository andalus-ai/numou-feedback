# Quarkus 4 migration — Feedback capability

## Target

- Quarkus platform BOM: 4.0.2
- Java: 21 minimum; use the framework checkout's supported JDK (Java 25 is supported and recommended by Quarkus 4).
- Runtime module: `feedback-runtime-quarkus`
- Host application owns the final Quarkus application plugin, HTTP security configuration and Survey CDI composition.

The Feedback reactor imports the Quarkus 4.0.2 BOM at its root so Quarkus extensions used by the optional runtime resolve from one aligned platform. Do not add independent versions to individual Quarkus extensions.

## Upgrade procedure

1. Upgrade the framework/host checkout to a Quarkus 4-compatible parent and Maven plugin. The host's `quarkus-maven-plugin` must use the same 4.0.2 platform line as this capability.
2. Use Java 21 or newer. Keep the repository's compiler release aligned with the framework parent; do not silently lower a Java 25 build to Java 21.
3. Run the Quarkus updater from the host reactor where the actual application plugin and complete dependency graph are available:
   `./mvnw io.quarkus.platform:quarkus-maven-plugin:4.0.2:update -N -Dstream=4.0`
4. The Feedback REST adapter now uses Jackson 3 databind (`tools.jackson.databind`) and the `tools.jackson.core:jackson-databind` artifact. Its answer codec tests use the Jackson 3 `ObjectMapper`. Jackson annotations, if introduced, remain under `com.fasterxml.jackson.annotation`. Verify serialization behavior in the host before release.
5. Review Hibernate ORM 8 / Jakarta Persistence 4, Vert.x 5 / Netty 4.2, Jakarta REST 4, and OpenTelemetry configuration changes wherever the host composes those APIs.
6. Run the complete framework reactor, runtime adapter tests, host-composition tests, and PostgreSQL Testcontainers suite with Docker enabled.

## Compatibility constraints

- Keep the domain and application modules framework-free.
- Keep Quarkus dependencies confined to the optional runtime adapter and host composition.
- Keep PostgreSQL persistence and Flyway migrations framework-neutral; do not rewrite released migrations as part of a framework upgrade.
- Preserve tenant predicates, authorization-before-idempotent-replay, optimistic concurrency, transactional outbox writes, and post-commit domain-event clearing.
- Do not add Quarkus 4 transitive dependencies to the domain module.
- Do not claim migration completion until the host build and tests pass.

## Verification status

The platform BOM alignment is merged. The Feedback REST adapter's databind imports and dependency have been migrated to Jackson 3 in the M8.2 branch. This detached capability repository inherits its parent from the framework checkout and cannot by itself prove the effective host plugin version or full reactor compatibility. No Maven build, Testcontainers run, or host-composition test is claimed by this change. Those checks remain required before treating the runtime upgrade as verified.
