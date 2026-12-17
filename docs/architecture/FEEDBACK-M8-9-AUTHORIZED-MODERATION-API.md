# M8.9 — Authorized moderation API and audit history

## HTTP contract

Base path: `/api/v1/feedback/{feedbackId}/moderation-decisions`

- `POST` records a moderation decision.
- `GET` returns a newest-first, paginated moderation decision history for the Feedback aggregate.
- Both responses are private and non-cacheable (`Cache-Control: no-store, private`).

POST requires an `Idempotency-Key` header and a body containing only:
- `targetType`
- `targetId`
- `action`
- `reasonCode`
- `expectedResourceVersion`

Tenant ID, moderator ID and decision timestamp are never accepted from request JSON, query parameters or headers. Tenant and moderator are resolved from the host-provided `FeedbackModerationRequestContext`; decision time comes from the injected Clock. The API returns 201 for a new decision and 200 for an idempotent replay. The idempotency fingerprint excludes the server-generated decision timestamp, so a retry arriving later still resolves to the original decision instead of being rejected as a different request.

GET accepts bounded `limit` (default 25, maximum 100) and `offset` (default 0, maximum 100000). It returns decision metadata only, never feedback body, respondent answers or attachment content.

## Host integration requirements

The optional Quarkus runtime requires the host to provide:
- `FeedbackModerationRequestContext`: derives the authenticated moderator and trusted active tenant; it must reject missing authentication.
- `ModerationAccessPolicy`: authorizes each write against the authenticated principal, tenant, parent Feedback, target and action.
- `ModerationHistoryAccessPolicy`: separately authorizes access to audit history; write permission does not imply audit-read permission.

The runtime wires the Feedback PostgreSQL repository and application handlers. It also supplies `@DefaultBean` implementations that deny moderation and history access and throw when tenant/principal context is requested. A host can override these defaults with authenticated implementations. Missing host security integration therefore fails closed at request time rather than silently allowing access or preventing unrelated public-invitation composition.

## Persistence and audit

History is queried with both tenant and parent Feedback predicates, ordered by `decided_at DESC, decision_id DESC`, and bounded by limit/offset. Decisions remain append-only. The existing atomic write path still persists the decision, target state, idempotency mapping and privacy-safe outbox event in one transaction.

A correction is a new decision, never an update or deletion. History endpoints expose moderator identifiers to authorized auditors; hosts should apply their own audit retention and access monitoring.

## Unsupported target

Review moderation remains explicitly unsupported until the Feedback-to-review ownership contract is defined. It is not inferred from tenant equality. The endpoint returns a conflict-style unsupported-target response for that case.

## Verification

Added application authorization/pagination tests, PostgreSQL tenant-scoped history tests, and resource tests verifying trusted tenant/moderator context and no-store responses. These tests have not been executed in this environment. No Maven, Quarkus augmentation, Docker/Testcontainers or host-reactor success is claimed.
