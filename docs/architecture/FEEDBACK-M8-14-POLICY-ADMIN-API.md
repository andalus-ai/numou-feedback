# M8.14 — Authorized moderation policy administration API

## Scope

This milestone exposes tenant-scoped policy administration through the optional Quarkus runtime:
- `POST /api/v1/feedback/moderation-policies` creates a policy at revision 1.
- `PUT /api/v1/feedback/moderation-policies/{policyId}` appends the next revision using the required `expectedVersion`.
- `GET /api/v1/feedback/moderation-policies/{policyId}` reads the current revision.
- `GET /api/v1/feedback/moderation-policies/{policyId}/revisions` returns bounded, newest-first immutable history.

The API accepts policy configuration only. Tenant and administrator identity are derived from `FeedbackModerationRequestContext`; neither can be supplied in JSON, query parameters or headers. Policy IDs for new policies are generated server-side.

## Authorization boundaries

Writes use the existing `ModerationPolicyAccessPolicy` through `SaveModerationPolicyHandler`. Reads and revision history use the separate `ModerationPolicyHistoryAccessPolicy`, checked before repository access. Both Quarkus defaults deny access; the host must supply authenticated, tenant-aware implementations.

Responses are marked `Cache-Control: no-store, private`. Missing policy reads return 404; authorization failures return 403; stale expected versions return 409; invalid input returns 400.

## Persistence and concurrency

The PostgreSQL adapter reads current revisions and revision history with tenant and policy predicates. History is ordered by version descending and uses bounded limit/offset pagination. The existing save path performs a compare-and-set on the policy pointer and inserts the immutable revision in one transaction. A stale update cannot overwrite a newer revision.

No new migration is required: M8.10's pointer/revision schema already stores the complete immutable history.

## Deliberate boundaries

This API configures policy only. It does not accept classifier scores, evaluate content, execute AUTO_HIDE, create moderation decisions, or call Workflow. Those remain internal trusted application flows with separate authorization and transactional outbox requirements.

## Verification

Added application tests for read authorization-before-repository-access and bounded history, plus PostgreSQL coverage for tenant isolation, descending revision order and pagination. Tests have been authored but not executed in this environment; no Maven, Quarkus augmentation, Testcontainers or host-reactor success is claimed.
