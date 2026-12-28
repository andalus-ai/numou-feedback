# Repository guidance

## Purpose and boundaries

Numou Feedback is a reusable, tenant-owned capability. Keep it usable from a modular monolith or a separately deployed service. Do not turn it into a Support, Survey, Identity, Customer, Document, Notification, or Workflow implementation.

- Feedback owns submissions, triage state, ratings/reviews, discussion, invitation grants, lifecycle commands, moderation policies and their integration events.
- Survey owns survey definitions, respondent sessions, answer validation, scoring and survey lifecycle.
- Support owns support cases, conversations and SLAs.
- Document owns binary storage, scanning, versions, retention and download authorization.
- Identity/Security owns authentication and authorization infrastructure; Feedback consumes host-provided policy ports.
- Workflow owns escalation orchestration, approval assignment, deadlines and retries. Notification owns delivery channels.
- Resolve actor identity and permissions through host-provided Identity/Security ports. Never treat an actor reference as authorization.

## Module boundaries

- `feedback-domain`: domain model and invariants; no framework, SQL, HTTP or runtime dependencies.
- `feedback-application`: commands, queries, use cases and inbound/outbound ports.
- `feedback-postgres-adapter`: PostgreSQL implementation and versioned migrations.
- `feedback-survey-adapter`: anti-corruption layer to Survey contracts.
- `feedback-rest-adapter`: transport mapping only; no business rules.
- `feedback-runtime-quarkus`: optional composition and runtime integration.

Do not introduce duplicate shared primitives when a compatible Foundation contract exists. Keep adapters replaceable.

## Mandatory invariants

1. Every read and write is tenant-scoped. Include `tenant_id` in authoritative SQL predicates and tenant-aware foreign keys.
2. Never trust a client-supplied tenant identifier. Resolve tenant and actor from authenticated host context; public invitation flows derive scope only from the resolved opaque invitation.
3. Authorization belongs in application use cases through explicit host-provided policy ports. A resource ID or actor ID is not proof of access.
4. Use idempotency keys for externally retried commands. Persist the tenant-scoped key and request fingerprint atomically with the state change; reject key reuse for a different command.
5. Persist aggregate state and its outbox events in the same database transaction. Delivery is at-least-once; consumers deduplicate by event ID.
6. Use optimistic concurrency for aggregate updates. Never silently overwrite a newer version.
7. Clear in-memory domain events only after the database commit succeeds.
8. Do not put feedback body text, respondent answers, bearer tokens, credentials or personal data in outbox payloads or logs unless a reviewed contract explicitly requires it.
9. Keep public and internal comment visibility explicit in both authorization and SQL predicates.
10. Never expose pending or unscanned Document evidence as available.
11. Migrations are append-only. Never rewrite an already released migration; preserve ordering and document compatibility.
12. Public Feedback reads must suppress hidden and spam-flagged records. Public comment reads must also suppress hidden/spam comments and comments under hidden/spam Feedback parents. Keep internal/staff reads separate and require host authorization.
13. Moderation APIs must derive tenant and moderator identity from host-authenticated context, never request data. Authorize writes and audit-history reads separately before repository access. Keep history tenant-scoped, bounded, newest-first and free of feedback/answer content.
14. Moderation policy administration must be tenant-scoped, host-authorized and optimistic-concurrency protected. Revisions are append-only; persist the policy revision whenever an evaluation is applied to a moderation decision. PostgreSQL policy reads and writes must include tenant scope, and revision pointer updates plus immutable revision inserts must commit atomically.
15. Escalation and manual-review orchestration are owned by Numou Workflow. Feedback may persist privacy-safe, idempotent outbox requests but must not invoke remote Workflow or implement its workflow/task lifecycle or notification delivery.
16. When a moderation decision follows a policy evaluation, persist the exact tenant-owned policy ID, immutable revision, disposition and bounded scores with the decision in the same transaction as target state, audit and outbox. Include policy provenance in idempotency fingerprints and privacy-safe events; never persist raw content or classifier explanations.
17. Policy selection/evaluation inputs (tenant, group, content type, classifier scores and evaluation time) must come from trusted host context, persisted Feedback metadata and moderation infrastructure, never public client fields. Policy selection must be tenant-scoped, use the current immutable revision, enforce effective periods, and fail closed on equal-specificity ambiguity.
18. Policy evaluation alone must not mutate moderation state or invoke remote Workflow. AUTO_HIDE, ESCALATE and MANUAL_REVIEW require explicit authorized orchestration; any Workflow side effect must be driven from a committed transactional outbox.
19. Moderation policy administration APIs must derive tenant and administrator from trusted host context. Policy writes and policy reads/history require separate host authorization before persistence; updates require expected-version concurrency, revisions remain append-only, and revision history must be tenant-scoped, bounded and newest-first. Runtime defaults must deny policy management and reads.
20. Policy execution must authorize trusted host actors before reads, fence the exact current policy revision and target resource version, and atomically persist execution audit, tenant-scoped idempotency and outbox. AUTO_HIDE additionally commits target visibility and moderation decision in that same transaction. ESCALATE and MANUAL_REVIEW only enqueue privacy-safe Workflow requests; never call Workflow synchronously. Review targets remain disabled until explicit ownership is established.
21. Deliver committed outbox events only after a lease is committed; acknowledge only after downstream acceptance. Reuse the existing Feedback outbox and lease token. Workflow delivery must use an atomic create-or-get contract keyed by tenant plus outbox event ID so retries and lost responses cannot create duplicate tasks. Never trust tenant values inside event JSON, never forward Feedback content or respondent answers, and never call Workflow inside a database transaction. Unknown event types must fail visibly and dead-letter rather than be silently acknowledged. Metrics must not use tenant, Feedback or event IDs as labels.
22. Workflow task callbacks must be authenticated by the host adapter; tenant and principal come only from verified integration context. Authorize before task lookup. Persist the Workflow task correlation after idempotent create-or-get delivery. Callback event IDs are tenant-scoped and fingerprinted; enforce monotonically increasing Workflow versions and a forward-only state machine, with terminal states immutable. Record callback receipt, task projection and status-change outbox atomically. Workflow approval/rejection must not directly mutate or republish Feedback content; route resulting moderation actions through existing authorized decision paths.
23. Workflow APPROVED/REJECTED outcomes may enter moderation only through `ApplyModerationWorkflowOutcomeHandler` and the existing `RecordModerationDecisionHandler`. The host outcome policy must resolve the tenant-scoped task/execution, verify approval quorum and human approver, and derive target/version/provenance from persisted execution state. Enforce tenant equality, callback-scoped idempotency and callback time. Never infer HIDE/RESTORE from status alone; CANCELLED/FAILED are lifecycle-only. Replay must retry decision application after a lifecycle commit without duplicating a decision.
24. Human Workflow approvals must be recorded through `RecordModerationWorkflowApprovalHandler`, with host authorization before task lookup, tenant-scoped idempotency, one immutable vote per distinct human, no self-approval by the execution initiator, and an atomic approval receipt plus privacy-safe outbox event. The outcome handler must always wrap the host action mapper with `QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy`; APPROVED requires the persisted distinct-human quorum and no rejection vote, while REJECTED requires a persisted human rejection vote. Persist execution ID, vote counts and a digest of the immutable approval set with the moderation decision. Never trust callback JSON or Workflow service identity as proof of human approval.

## Quarkus 4 platform rules

- The capability BOM alignment target is Quarkus 4.0.2; keep all Quarkus extensions on the imported platform BOM.
- Quarkus 4 requires Java 21 or newer. Preserve the framework parent's configured compiler release rather than independently downgrading it.
- Keep Quarkus dependencies out of `feedback-domain` and `feedback-application`.
- Treat Jackson 3, Hibernate ORM 8 / Jakarta Persistence 4, Vert.x 5, Netty 4.2 and Jakarta REST 4 as migration boundaries. Check source/API usage before changing dependencies or imports.
- The host application must align its Quarkus Maven plugin with the platform BOM and provide the Survey and authorization CDI composition.
- Do not claim Quarkus 4 migration complete until the complete host reactor and integration suites pass. See [Quarkus 4 migration](docs/architecture/QUARKUS-4-MIGRATION.md).

## Implementation and verification

- Add domain tests for invariants and application tests for authorization, tenant isolation, idempotency and failure behavior.
- Add PostgreSQL integration tests for SQL predicates, unique constraints, transaction rollback, concurrency and outbox atomicity.
- PostgreSQL Testcontainers tests must apply the complete ordered migration chain, not a hand-selected subset.
- Test event payloads for privacy: never serialize feedback text, respondent answers, invitation bearer tokens or actor PII.
- Run the narrow module tests and the complete supported reactor build where dependencies are available. State clearly when Docker, host composition or external modules prevent verification.
- Do not claim a build, test, CI run or production readiness unless the corresponding evidence exists.
- Keep one coherent milestone per pull request; do not mix unrelated capability work.
25. The Quarkus Workflow approval endpoints require an authenticated human principal and derive tenant/actor exclusively from `FeedbackModerationRequestContext`. Only actor type `user` may cast a vote. Vote authorization and approval-history authorization are separate host ports, both deny by default; history authorization must run before any approval repository read. Never expose a public callback that fabricates human votes. See [M8.20 Quarkus Workflow approval runtime](docs/architecture/FEEDBACK-M8-20-QUARKUS-WORKFLOW-APPROVAL-RUNTIME.md).
26. Workflow callbacks enter only through the authenticated Quarkus callback boundary. Tenant and Workflow principal come from a host-verified service identity via `WorkflowCallbackRequestContext`; its `callbackVerified()` must fail closed. `ModerationWorkflowCallbackAccessPolicy` defaults to deny. Never accept tenant/principal from callback JSON or treat callback status as a human approval or moderation action. Only a host-owned `ModerationWorkflowOutcomeDecisionPolicy` may map persisted execution state to a decision; the default produces no decision. See [M8.21 authenticated Workflow callbacks](docs/architecture/FEEDBACK-M8-21-AUTHENTICATED-WORKFLOW-CALLBACKS.md).
