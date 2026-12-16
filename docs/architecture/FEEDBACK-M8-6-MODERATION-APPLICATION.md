# M8.6 — Moderation application boundary

## Scope

This slice introduces the application command for recording a moderation decision. It deliberately does not add SQL or HTTP behavior. The domain decision from M8.5 remains immutable and framework-independent.

## Flow

1. The host supplies the authenticated tenant and moderator identity. REST clients must not be allowed to choose trusted identity values.
2. `ModerationAccessPolicy` authorizes the exact tenant, Feedback parent, target, and action.
3. The handler computes a stable SHA-256 request fingerprint and checks the tenant-scoped idempotency result.
4. The handler creates the immutable `ModerationDecision` and delegates to `ModerationDecisionRepository.recordAtomically`.
5. The adapter must compare the target's current version with `expectedResourceVersion`, append the decision, apply visibility/spam state, persist the idempotency result and write a privacy-safe outbox event in one transaction.

## Adapter contract requirements

- Every query and mutation includes tenant scope; target lookup must prove the target belongs to the supplied Feedback aggregate.
- A stale version fails atomically and does not append a decision, change target state, or publish an event.
- Idempotency uniqueness is tenant-scoped. A key reused with a different fingerprint is a conflict, not a replay.
- Decision history is append-only. A restore/undo is a new decision, never an update or delete.
- Outbox payloads contain identifiers, action, reason code, decision ID and version only. Never include feedback/comment/review text, respondent answers, invitation tokens or moderator PII.
- The adapter must clear any in-memory domain events only after commit succeeds.

## Explicit non-goals

This is not an account sanction engine, Support case moderation, general trust-and-safety service, or authorization implementation. The host owns principal resolution and policy evaluation. The Feedback PostgreSQL adapter owns transaction and SQL correctness.

## Verification status

The application contracts were aligned with existing Feedback command/port conventions. The full Maven reactor and unit tests have not been run in this environment; adapter transaction and concurrency behavior remain unverified until the PostgreSQL slice and host-reactor CI execute.
