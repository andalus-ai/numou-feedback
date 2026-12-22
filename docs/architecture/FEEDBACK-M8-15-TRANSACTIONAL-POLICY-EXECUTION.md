# M8.15 — Transactional moderation policy execution

## Scope

This milestone adds an internal, host-authorized policy execution use case. It consumes trusted tenant, actor, target metadata and classifier signals; it is not exposed as a public REST endpoint.

The execution path:
1. Authorizes the trusted host service/actor before policy reads.
2. Checks the tenant-scoped idempotency key and request fingerprint.
3. Selects the most-specific current policy revision using the existing evaluation handler.
4. Re-reads the policy to obtain revision-bound approval requirements.
5. Persists the outcome through one PostgreSQL transaction, rechecking and locking the current policy pointer so a concurrent policy update cannot silently change the revision being executed.

## Outcome semantics

| Disposition | Transactional behavior | Outbox event |
|---|---|---|
| AUTO_HIDE | Lock target, compare expected version, hide it, increment moderation version, append immutable moderation decision and policy execution audit | `feedback.moderation-decision-recorded.v2` |
| ESCALATE | Lock and validate target/version; append immutable policy execution audit without changing visibility | `feedback.moderation-escalation-requested.v1` |
| MANUAL_REVIEW | Lock and validate target/version; append immutable policy execution audit without changing visibility | `feedback.moderation-review-requested.v1` |
| NO_MATCH | Return a no-match result; no state change or outbox event | None |

For AUTO_HIDE, target state, decision provenance, execution audit, idempotency mapping and outbox event commit or roll back together. For ESCALATE and MANUAL_REVIEW, execution audit, idempotency mapping and outbox event commit together. The target is locked and its expected version checked, but not mutated.

The event payload contains only identifiers, policy revision, bounded classifier scores, disposition, required approvals and resource versions. It never includes feedback text, respondent answers, raw classifier explanations or personal data.

## Idempotency and concurrency

The tenant-scoped idempotency mapping is reserved inside the same transaction using a deferred foreign key to the execution audit row. Concurrent reuse of the same key cannot apply two outcomes. Reusing a key with a different fingerprint is rejected.

The repository locks the current policy pointer with `FOR SHARE` and checks that it is enabled and still points at the evaluated revision. It then locks the tenant/Feedback-scoped target and verifies the expected moderation version. A policy revision race or stale target causes rollback.

## Workflow boundary

No remote Workflow call occurs in this transaction. ESCALATE and MANUAL_REVIEW are durable outbox requests for a later delivery adapter to consume. Numou Workflow remains responsible for approvals, task lifecycle, assignment and orchestration. This milestone does not yet implement the outbox consumer or Workflow dispatch/reconciliation; that is the next integration step.

## Deliberate limitations

- REVIEW targets remain rejected until an explicit Feedback-to-review ownership and authorization contract exists.
- NO_MATCH does not reserve an idempotency key because it produces no durable execution or side effect.
- The execution use case is internal and has a fail-closed host authorization provider by default.
- Delivery is at-least-once; downstream consumers must deduplicate by outbox event ID.

## Verification

Added application tests for authorization-before-access, exact policy revision fencing and execution command construction. Added PostgreSQL Testcontainers coverage for AUTO_HIDE atomicity/replay, ESCALATE and MANUAL_REVIEW outbox-only behavior, stale policy revision rejection, and rollback when outbox insertion fails. Tests are authored but have not been executed in this environment; no Maven, Quarkus, Docker/Testcontainers or host-reactor success is claimed.
