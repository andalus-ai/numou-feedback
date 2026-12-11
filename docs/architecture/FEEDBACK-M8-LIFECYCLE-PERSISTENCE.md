# M8 — Feedback lifecycle persistence

## Goal

Complete the persistence side of the Feedback aggregate lifecycle before exposing staff-facing management endpoints. The current aggregate supports triage, priority changes, resolution, reopening, and closure in memory, but the persistence port currently exposes only submission and tenant-scoped lookup. A lifecycle transition therefore has no supported durable write path.

## Scope

M8 is intentionally split into a persistence foundation and a later management-API milestone.

### Required application contract

- Add an explicit aggregate update operation to the Feedback persistence port.
- Add a lifecycle command/use case that loads by `(tenantId, feedbackId)`, authorizes the actor through a host-provided policy, applies one valid domain transition, and persists the resulting aggregate.
- Keep the domain aggregate authoritative for transition rules; do not duplicate the transition matrix in REST resources or SQL.
- Require an idempotency key for externally retried lifecycle commands. The key must be tenant-scoped and bound to the requested operation/aggregate so a retry cannot silently replay a different command.

### PostgreSQL transaction

The adapter must atomically:

1. Update the aggregate using `WHERE tenant_id = ? AND id = ? AND version = expected_version`.
2. Persist the new priority/status, version, and updated timestamp.
3. Insert all newly raised domain events into the outbox.
4. Persist the lifecycle idempotency result.
5. Commit only when all steps succeed.

A zero-row version-checked update is an optimistic-concurrency conflict, not a successful no-op. A repeated idempotency key must return the original outcome without emitting another event. Roll back aggregate, idempotency, and outbox writes together on every failure.

## Security requirements

- Tenant scope is derived from authenticated host context, never accepted from an untrusted request body.
- A host-provided authorization port must check the actor's permission to triage/change priority/resolve/reopen/close the target feedback item.
- Do not authorize by actor ID or possession of FeedbackId.
- Keep authorization outside the domain model and persistence adapter.
- Return a non-enumerating not-found/forbidden policy at the transport boundary, consistent with the host Security capability.

## Required tests

- Each allowed and forbidden lifecycle transition.
- Cross-tenant lookup and update attempts.
- Unauthorized actor cannot mutate state.
- Two concurrent updates with the same expected version: exactly one succeeds.
- Retry with the same idempotency key does not duplicate state changes or outbox events.
- Same key in different tenants is isolated.
- Transaction rollback leaves no partial aggregate, idempotency, or outbox record.
- Event payload contains identifiers and state transition metadata only, not feedback description or actor PII.

## Exit criteria

- Application contract and PostgreSQL implementation are present.
- PostgreSQL integration tests exercise transaction and concurrency behavior.
- Migration is append-only and compatible with V1–V7.
- The complete supported framework reactor and host composition tests pass.
- README accurately states which modules and integrations have actually been verified.

## Follow-on M9

After M8 is durable, add tenant- and permission-scoped staff management APIs: list/search, detail, triage, priority, status transitions, and audit-friendly pagination. Do not expose internal comments or private evidence through public respondent endpoints.
