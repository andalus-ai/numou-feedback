# M8.5 — Moderation domain foundation

## Scope

Feedback owns moderation decisions for Feedback submissions, comments and reviews.
It does not own Support cases, account sanctions, identity resolution, survey answer
moderation workflows, or a generic organization-wide trust-and-safety platform.

This milestone introduces immutable domain contracts only. Persistence, staff
queues, authorization wiring, HTTP endpoints and analytics follow in later steps.

## Domain model

- `ModerationDecision`: immutable, tenant-scoped audit decision tied to a parent
  Feedback aggregate and a typed target.
- `ModerationTargetType`: Feedback, comment or review.
- `ModerationAction`: hide/restore content and set/clear a spam flag.
- `ModerationReasonCode`: stable reason taxonomy, not free-form user content.
- `expectedResourceVersion`: caller-observed resource version used by the
  application/persistence layer for optimistic concurrency.

The decision stores opaque moderator identity through `FeedbackActor`. Identity
resolution and permission checks remain host-owned. A decision is not authorization.

## Invariants

1. Tenant scope is mandatory and must be enforced again by repository predicates
   and tenant-aware foreign keys; the domain object alone is not an isolation boundary.
2. A Feedback target's target ID must equal its parent Feedback ID.
3. Restore and spam-clear decisions require the explicit `FALSE_POSITIVE` reason.
4. Decisions are append-only audit facts. Corrections are new decisions, never edits
   or deletes of prior decisions.
5. Do not persist moderation notes, raw content, respondent answers, bearer tokens
   or personal data in the decision record or event payload.
6. Application use cases must authorize the moderator and verify the target belongs
   to the tenant before appending a decision.
7. Content visibility and spam state are separate from the Feedback lifecycle status.
   Moderation must not silently transition a Feedback item to rejected or closed.
8. Repository writes must compare the target's expected version and append the
   decision atomically with the moderation state/outbox event.

## Next implementation slices

- Add application commands and policy/repository ports for recording decisions.
- Add PostgreSQL append-only audit storage with tenant-scoped indexes and concurrency.
- Add moderation queue queries with cursor pagination and explicit filters.
- Add staff REST endpoints only after host authorization and actor context contracts
  are confirmed.
