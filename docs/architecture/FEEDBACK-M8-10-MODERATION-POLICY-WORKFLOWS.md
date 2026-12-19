# M8.10 — Moderation policy and workflow integration

## Ownership

Feedback owns moderation policy configuration, versioned evaluation rules, moderation decisions and privacy-safe escalation facts. Identity/Security remains host-owned and authorizes policy administration and moderation actions. Numou Workflow owns task orchestration, approval assignment, deadlines and retries. Notification owns delivery channels. Feedback does not embed a workflow engine or notification transport.

## Policy scope and evaluation

A policy is tenant-owned and may optionally narrow by group and content type. Target type is explicit. Each immutable revision includes an effective interval, enabled state, auto-hide confidence threshold, escalation risk threshold and required approval count.

Evaluation is deterministic:
1. Disabled, out-of-window or nonmatching scope returns NO_MATCH.
2. Risk at or above the escalation threshold returns ESCALATE.
3. Otherwise confidence at or above the auto-hide threshold returns AUTO_HIDE.
4. Remaining matches return MANUAL_REVIEW.

Scores use integer ranges (risk 0–100, confidence 0–10000 basis points) to avoid floating-point threshold drift. Policy version is included in every evaluation result. Hosts should calibrate thresholds carefully; a threshold of 10000 limits automatic hiding to the maximum confidence score.

## Policy administration

SaveModerationPolicyHandler checks that policy tenant equals trusted tenant context, authorizes through ModerationPolicyAccessPolicy before repository access, checks the expected current version, and requires the proposed revision to be exactly expectedVersion + 1. Repository implementations must perform pointer update and append-only revision insert atomically.

## Workflow integration

ModerationWorkflowPort is an outbound escalation contract. It carries tenant, Feedback/target identifiers, policy revision and approval count, but no submitted content, survey answers, attachment data, bearer tokens or actor PII. Implementations must enqueue idempotently using the correlation key and publish through host Workflow/Notification capabilities. This milestone does not ship a duplicate workflow engine or notification provider.

## Persistence

V10 introduces a tenant-scoped policy pointer and append-only revision table. A deferred composite foreign key allows pointer and first revision to be created in one transaction while ensuring the pointer references a real revision at commit. Revision UPDATE/DELETE statements are suppressed at the database boundary.

## Limitations

M8.10 established the domain/application contracts and migration. M8.11 now supplies the PostgreSQL repository; the REST administration API, workflow outbox dispatcher and full host wiring remain follow-up work. Policy evaluation does not itself execute a moderation decision; callers must apply the result through separately authorized moderation flows. Review target execution remains blocked pending an explicit Feedback-to-review ownership contract. Tests and migration execution have not been run in this environment.


## M8.11 PostgreSQL persistence

`PostgresModerationPolicyRepository` implements tenant-scoped current-revision lookup and append-only revision writes. New policies create a pointer and first revision in one transaction; updates advance the pointer with an expected-version predicate and append the next revision in the same transaction. The deferred composite foreign key in V10 ensures the pointer references a revision at commit. A stale writer cannot advance the pointer, and failed revision inserts roll back the pointer change.

The Testcontainers suite applies the complete ordered migration chain and verifies tenant isolation, revision advancement, immutable history and stale-writer rollback. These tests are authored but have not yet been executed in this environment.


## M8.12 — Policy provenance on moderation decisions

A moderation decision may carry an optional `ModerationPolicyEvaluation`. When present, the exact policy ID and revision, disposition, risk score and confidence basis points are written to the immutable decision row. V11 enforces all-or-none provenance, score ranges and a tenant-scoped composite foreign key to the immutable policy revision.

The same transaction now writes target state, decision audit, provenance, privacy-safe outbox event and idempotency mapping. Policy provenance participates in the request fingerprint, so reusing an idempotency key with a different policy revision or evaluation outcome is rejected. Audit-history reads hydrate the same evaluation object. The outbox includes only policy identifiers, revision and bounded numeric outcome metadata; no feedback content or classifier explanation is emitted. Decisions without provenance retain the v1 event contract; decisions with provenance publish the additive v2 event contract.

Legacy/manual decisions remain supported with null provenance. AUTO_HIDE evaluations are constrained to HIDE_CONTENT decisions. Policy evaluation remains separate from policy selection and authorization: callers must supply an evaluation from a trusted server-side policy path, and the existing moderation access policy still authorizes the action.

V11 migration and Testcontainers coverage are authored but have not been executed in this environment.
