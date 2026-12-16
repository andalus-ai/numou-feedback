# Numou Feedback Capability

**Milestone:** M8.1 — Quarkus 4.0.2 platform alignment and lifecycle verification  
**Status:** M0–M8 PostgreSQL integration hardening are merged to `main` (PR #3). This branch aligns the capability BOM to Quarkus 4.0.2 and documents host migration requirements. Testcontainers execution, concurrent idempotency verification and host authorization composition remain outstanding. Apply V1–V8 in order.

## Purpose

Feedback is a reusable, tenant-owned capability for comments, bug reports, ideas, error reports, complaints, reviews and future feedback kinds. It is independent of Support and Survey and may be composed into standalone applications, modular monoliths or distributed deployments.

## M6 public invitation API

The optional `feedback-runtime-quarkus` module exposes the following anonymous respondent endpoints:

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/feedback/public/invitations/{token}` | Resolve invitation and return safe survey metadata |
| POST | `/api/v1/feedback/public/invitations/{token}/responses` | Start a response |
| GET | `/api/v1/feedback/public/invitations/{token}/responses/{responseId}` | Read the respondent's own session |
| PUT | `/api/v1/feedback/public/invitations/{token}/responses/{responseId}/answers/{questionId}` | Save or clear one answer |
| POST | `/api/v1/feedback/public/invitations/{token}/responses/{responseId}/submit` | Submit through the invitation quota reservation workflow |

Start request:

```json
{ "respondentId": null }
```

Answer request examples:

```json
{ "text": "My answer" }
{ "number": 8 }
{ "bool": true }
{ "choice": ["option-a"], "other": "" }
{ "ranking": ["option-b", "option-a"] }
{ "matrix": { "row-a": ["column-1"] } }
```

The metadata endpoint returns only a question count; question definitions are returned with the response session after Survey applies conditional visibility. Scoring rules and answer keys are never serialized. The Survey capability remains authoritative for response lifecycle, question visibility, answer validation, scoring and thank-you behavior. Feedback resolves the bearer invitation for every operation, derives the tenant and survey from the persisted invitation, and checks that response IDs belong to that survey. Client-supplied tenant IDs are never accepted.

The raw 256-bit bearer token is never persisted; only its SHA-256 hash is stored. Responses use `Cache-Control: no-store`, `X-Content-Type-Options: nosniff` and `Referrer-Policy: no-referrer`. Configure reverse-proxy access logs to redact the invitation path token because it is a bearer credential.

## Public endpoint abuse controls

- A PostgreSQL-backed fixed-window limiter is shared across application instances.
- The default is 60 requests per minute per valid invitation token; configure with `numou.feedback.public-invitations.requests-per-minute`.
- Disable the endpoint with `numou.feedback.public-invitations.enabled=false`.
- Rate-limit rows older than 48 hours are pruned hourly by the optional Quarkus scheduler.
- The limiter deliberately validates the token before creating a bucket, preventing arbitrary invalid tokens from filling the limiter table.
- This is a per-invitation limit, not a CAPTCHA or per-client bot defense. Production deployments should additionally apply WAF/reverse-proxy abuse controls and optional CAPTCHA/bot verification at the edge.
- Configure the host request-body limit (for example, `quarkus.http.limits.max-body-size=64K`) and redact invitation tokens from reverse-proxy access logs.

## Runtime composition

`feedback-runtime-quarkus` is an optional HTTP/runtime adapter. The host application must provide the Survey `ResponseUseCase` and `SurveyAuthoringUseCase` CDI beans. The Feedback runtime supplies the PostgreSQL invitation repository, Survey bridge, application handlers, rate limiter and public REST resource. It does not silently select Survey's in-memory demo adapters for production.

Apply `V6__feedback_public_invitation_rate_limits.sql` through the host's migration runner before enabling the endpoint. The runtime expects the existing Feedback V1-V5 schema as well.

## Domain and ownership

- `Feedback` owns the original submission and its triage/resolution lifecycle.
- `FeedbackKind` is an extensible validated code, not a closed enum. Initial well-known codes: comment, bug, idea, error-report, complaint, review and other.
- `FeedbackActor` is an opaque principal reference. Feedback does not own User, Customer, Party or Employee identity.
- `FeedbackContext` stores bounded origin references only. It must not contain request bodies, credentials, stack traces or copied business records.
- Every aggregate is tenant-owned through the shared `TenantId` primitive.
- Domain events use the shared `DomainEvent` contract. Tenant, actor, correlation and idempotency metadata belong in the application/integration envelope, not duplicated into the neutral domain event abstraction.
- `FeedbackRepository` is a capability-owned persistence port. Reads require both `TenantId` and `FeedbackId`; adapters must enforce the tenant predicate in the authoritative query.

## Attachments and evidence

- Feedback owns the attachment association, tenant/feedback relationship, display metadata and evidence association lifecycle.
- The Document capability owns binary upload, storage provider selection, stored-byte checksum verification, document versions, retention and authorized downloads.
- Uploads use the existing Document upload-session lifecycle. Feedback does not proxy file bytes or implement a second storage path.
- Feedback stores the Document ID and exact Document version ID. It does not store bucket names, object keys, presigned URLs or binary content.
- A newly linked attachment begins as `PENDING_SCAN`. It must not be exposed as downloadable until the authoritative Document scanning workflow has confirmed it is safe.
- **Document scan contract is now defined, but end-to-end scanning is not yet operational.** Document migration V7 creates a tenant- and immutable-version-scoped scan result plus a durable scan job for every existing and newly inserted version. The provider-neutral `DocumentScanner` port and `DocumentScanResult` model define CLEAN / INFECTED / FAILED outcomes. However, a vendor scanner adapter, lease-claiming worker, result persistence/outbox event, and Feedback consumer are still pending. Until those are deployed, versions remain PENDING and Feedback attachments must remain unavailable. Never mark evidence AVAILABLE based on upload completion.
- Removing an attachment association does not delete the underlying Document, which may be referenced by other capabilities. Document authorization must be re-evaluated on every download.
- Malware-scanning integration remains a host/Document capability responsibility; do not mark evidence AVAILABLE based only on completed upload.

## Transactional outbox and delivery

- Feedback aggregate persistence and its domain events are committed atomically.
- Attachment metadata and its integration event are committed atomically.
- The PostgreSQL outbox uses `FOR UPDATE SKIP LOCKED`, lease expiry recovery, unique lease tokens (fencing), bounded retries and terminal dead-letter timestamps.
- Delivery is at-least-once. Consumers must deduplicate by `eventId` and enforce tenant authorization; broker acknowledgement is not a substitute for consumer idempotency.

## Lifecycle

```text
SUBMITTED -> TRIAGED
TRIAGED -> ACCEPTED | REJECTED | DUPLICATE
ACCEPTED -> IN_PROGRESS | CLOSED
IN_PROGRESS -> UNDER_REVIEW | RESOLVED | CLOSED
UNDER_REVIEW -> IN_PROGRESS | RESOLVED | CLOSED
RESOLVED -> REOPENED | CLOSED
REOPENED -> IN_PROGRESS | CLOSED
REJECTED | DUPLICATE -> CLOSED
CLOSED -> (terminal)
```

## Integration boundaries

| Capability | Relationship |
| --- | --- |
| Support | Feedback may link to a support case; Support remains the owner of case handling, SLAs and support conversations. |
| Survey | Survey owns respondent sessions, answer validation, scoring and survey definitions. Feedback owns public invitation grants and quota reservation. |
| Notification | Receives application-level delivery commands/events; Feedback domain does not send messages. |
| Workflow / Gamelan | May orchestrate triage and escalation through application contracts; workflow state is not duplicated in the aggregate. |
| Identity / Party / Customer | Actor references are resolved by host authorization and identity capabilities; no identity model is copied here. |
| Documents | Owns binary upload, storage, versions, scanning and authorized downloads. Feedback stores references only. |
| Timeline | May consume published feedback events as a projection; Timeline is not the write model. |
| Developer Portal / Iket | May submit API, SDK and integration feedback using stable kind/context references. |

## Security and privacy invariants

1. Tenant identity is mandatory and immutable on a Feedback aggregate and every attachment association.
2. Authorization is enforced by application use cases, not by possession of a FeedbackId, AttachmentId or DocumentId.
3. Actor references are not proof of authorization.
4. Context values are bounded references only; diagnostic secrets and PII redaction belong at ingestion boundaries.
5. Never trust client-supplied filename, MIME type, size or checksum as evidence metadata; use values returned by Document after upload completion.
6. Never expose a pending, rejected, archived or deleted document as feedback evidence.
7. Public invitation operations derive tenant/survey scope only from a successfully resolved opaque invitation token.
8. Do not log or cache raw invitation tokens or public response bodies containing personal data.
9. Public submission policy, rate limiting, moderation, retention and attachment scanning must not be bypassed by direct persistence access.

## Build

Run the Feedback reactor from the Numou framework checkout (the command below assumes this repository is mounted at `feedback/` beside `core/`):

```bash
mvn -f core/framework/pom.xml -pl ../../feedback -am test
```

This detached repository currently has no self-contained build entry point: its parent POM and shared Foundation/Survey artifacts are supplied by the framework checkout. Do not treat a repository-only Maven invocation as supported until dependency publication or a reproducible composite build is provided.

For the public API runtime, include the Quarkus runtime module in the host application and provide Survey's application-port beans. Apply migrations V1–V8 in order. PostgreSQL Testcontainers tests cover attachment persistence, tenant isolation, outbox lease recovery, invitation quota reservations, discussion comments, lifecycle compare-and-set, idempotent retry, outbox privacy and rollback; they still require execution in Docker-enabled CI before these milestones can be called verified.

## M7 — Discussion and comment threads

M7 adds append-only comments and replies to a Feedback item.

- Every comment is scoped to a tenant and a Feedback item.
- Visibility is explicit: `PUBLIC` or `INTERNAL`.
- A reply must reference a parent comment from the same tenant and Feedback item.
- A reply must have the same visibility as its parent; public threads cannot branch into internal notes.
- Public retrieval requires an explicit `PUBLIC` visibility predicate. The repository API does not provide an all-visibility shortcut.
- Internal visibility is not authorization. Both add and list use cases require the host-provided `FeedbackCommentAccessPolicy` port, which must delegate to the Security capability.
- Comment creation is idempotent per tenant and stores its `feedback.comment-added.v1` outbox event in the same PostgreSQL transaction.
- The event payload contains identifiers and visibility only; it deliberately excludes comment body text.
- M7 comments are append-only. Editing, deletion, moderation, attachments and rich-text rendering are not included.

See [Feedback M8 — Lifecycle persistence](docs/architecture/FEEDBACK-M8-LIFECYCLE-PERSISTENCE.md) for persistence contracts, integration-test coverage and remaining exit criteria. Repository engineering rules are in [AGENTS.md](AGENTS.md).

Migration order is V1 through V8: V6 public-invitation rate limits, V7 discussion comments and V8 lifecycle idempotency. M6 and M7 are both present on this repository's `main`; there is no separate M6 branch to reconcile.


## M8 — Durable lifecycle persistence

M8 adds an application-owned lifecycle command path and PostgreSQL persistence contract:

- Lifecycle actions are explicit application commands; the Feedback aggregate remains authoritative for valid state transitions.
- A host-provided `FeedbackLifecycleAccessPolicy` authorizes each actor/action/resource tuple. The runtime must bind this port to the authenticated Identity/Security context before enabling staff operations.
- Lifecycle commands require a tenant-scoped idempotency key. A SHA-256 fingerprint binds the key to the feedback item, action, priority, actor and command timestamp; reusing a key for a different command is rejected.
- PostgreSQL updates use `tenant_id + feedback_id + expected_version` compare-and-set semantics. State, outbox events and the lifecycle idempotency result are written in one transaction.
- Events are cleared from the in-memory aggregate only after commit. Event payloads contain identifiers and status transition metadata, never feedback text or actor PII.
- Migration `V8__feedback_lifecycle_idempotency.sql` adds the dedicated lifecycle idempotency table without changing the existing submission idempotency contract.

The REST/runtime adapter does not yet expose staff lifecycle endpoints; that is M9. M8's PostgreSQL integration tests now cover lifecycle persistence, retries, optimistic concurrency, rollback and event payload privacy, applying migrations V1–V8 in order. These tests have not yet been executed in Docker-enabled CI, and host authorization wiring remains outstanding. See [M8 lifecycle persistence](docs/architecture/FEEDBACK-M8-LIFECYCLE-PERSISTENCE.md).


## Quarkus 4 platform

The optional runtime is aligned to the Quarkus 4.0.2 BOM. The host application must use the matching Quarkus Maven plugin and provide authenticated Identity/Security and Survey CDI composition. Java 21 is the minimum supported by Quarkus 4; preserve the framework parent's configured compiler release. See [Quarkus 4 migration requirements](docs/architecture/QUARKUS-4-MIGRATION.md). BOM alignment alone does not establish runtime compatibility; the complete host reactor and Docker-enabled PostgreSQL integration suite must pass before the migration is considered verified.
