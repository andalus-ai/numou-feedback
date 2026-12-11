# M8 — Feedback lifecycle persistence

## Goal and delivery

M8 adds a durable, authorized lifecycle command path before staff-facing management APIs. The aggregate remains the authority for valid transitions. The application layer owns authorization and command idempotency; PostgreSQL owns atomic persistence and optimistic concurrency.

## Contracts

- `FeedbackLifecycleAction` is the explicit command vocabulary (triage, accept, reject, duplicate, start work, begin review, resolve, close, reopen and priority change).
- `FeedbackLifecycleAccessPolicy` is a host-provided port. It must resolve the actor through the authenticated Identity/Security context and authorize the requested action on the tenant-owned feedback item.
- `ChangeFeedbackLifecycleHandler` loads only by `(tenantId, feedbackId)`, checks authorization, binds the idempotency key to a SHA-256 request fingerprint and delegates the write.
- `FeedbackRepository.updateLifecycle` uses the version observed by the handler as its compare-and-set precondition.
- A retry returns the stored result and does not re-emit domain events. Reusing a key for another request is rejected.

## PostgreSQL transaction

The adapter performs these operations in one transaction:

1. Check for an existing tenant-scoped lifecycle idempotency record. A matching fingerprint returns the original result; a mismatched fingerprint is rejected.
2. Update `feedback_items` with a predicate on `tenant_id`, `id` and the expected `version`.
3. Insert all pending domain events into `feedback_outbox`.
4. Insert the lifecycle idempotency result.
5. Commit, then clear the aggregate's in-memory events.

A zero-row compare-and-set update is an optimistic-concurrency conflict. Any failure rolls back aggregate, idempotency and outbox writes. The new V8 migration is append-only and follows V1–V7.

## Security and privacy

- Tenant scope is derived from the authenticated host context, never from an untrusted request body.
- Actor IDs are opaque references, not authorization evidence.
- Authorization is performed before returning an idempotent replay result.
- The event payload contains identifiers and lifecycle state metadata only; never include title, description, comment text or actor PII.
- Transport adapters must apply the host's non-enumerating not-found/forbidden response policy.

## Verification / exit criteria

- Unit tests cover every action mapping, authorization denial, invalid transitions, request-key reuse and replay behavior.
- PostgreSQL Testcontainers tests cover tenant isolation, optimistic concurrency, idempotent retry, outbox atomicity and rollback.
- Run the complete supported framework reactor and host composition tests. This detached repository still depends on the Numou framework parent and shared Foundation/Survey artifacts; a repository-only Maven invocation is not a valid verification.
- Do not call M8 production-ready until those tests and the host authorization composition are verified.

## Follow-on M9

Add tenant- and permission-scoped staff APIs for list/search, detail, triage, priority and status changes, with stable pagination and audit-friendly filters. Keep internal comments and private evidence out of public respondent endpoints.
