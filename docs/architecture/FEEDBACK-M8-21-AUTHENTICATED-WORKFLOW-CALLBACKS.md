# M8.21 — Authenticated Workflow callback integration

## HTTP boundary

`POST /api/v1/feedback/workflow-callbacks` accepts only lifecycle facts:

- `workflowTaskId`
- `callbackEventId`
- `workflowVersion`
- `status`
- `occurredAt`

Tenant and Workflow principal are never accepted in the body. They are resolved by `WorkflowCallbackRequestContext` from the host's authenticated service identity. The context must explicitly return `callbackVerified() == true`; the default implementation is false.

The host must protect the endpoint with its service-authentication mechanism (OIDC/JWT with issuer/audience validation or mTLS identity mapping). Quarkus `@Authenticated` is an additional authentication gate, not a replacement for the host's callback verification. Do not trust a caller-provided signature-valid flag or arbitrary identity header.

## Processing guarantees

- `SynchronizeModerationWorkflowTaskHandler` invokes `ModerationWorkflowCallbackAccessPolicy` before task lookup.
- PostgreSQL task correlation is tenant-scoped; callback event IDs are idempotent and payload fingerprints reject event-ID reuse with changed facts.
- Workflow versions fence stale callbacks; lifecycle transitions are validated by the existing task repository.
- Lifecycle projection and status outbox event remain atomic in the PostgreSQL adapter.
- Terminal APPROVED/REJECTED outcomes pass through `ApplyModerationWorkflowOutcomeHandler`, which applies quorum enforcement and callback-scoped decision idempotency.
- A callback replay can repair a crash after lifecycle synchronization but before moderation decision persistence.
- CANCELLED/FAILED and nonterminal statuses update lifecycle only; they do not imply moderation decisions.
- The endpoint returns no-store headers and does not expose raw exception details.

## Required host composition

Provide all of the following:

1. `WorkflowCallbackRequestContext`: tenant and principal derived from the verified service identity; return true from `callbackVerified()` only after the host's cryptographic/authentication checks succeed.
2. `ModerationWorkflowCallbackAccessPolicy`: explicitly authorize the Workflow service principal for the callback tenant. The default denies.
3. `ModerationWorkflowOutcomeDecisionPolicy`: map only persisted Feedback execution/task correlation to an authorized moderation decision. Derive target, action, reason, expected resource version, and human attribution/provenance from persisted execution and approval records—not callback JSON. The default intentionally returns no decision, so callbacks can synchronize lifecycle without silently changing content.
4. Configure the PostgreSQL DataSource and apply the full migration chain.

The host mapper must distinguish a Workflow task's terminal status from the actual moderation action. In particular, an APPROVED task does not automatically mean HIDE or RESTORE; the action must be determined by the persisted moderation request and approval policy. REJECTED, CANCELLED and FAILED outcomes must not create a moderation decision unless a separately specified domain policy explicitly authorizes one.

## Ownership boundary

Workflow owns assignment, deadlines, human task orchestration and callback delivery. Feedback owns tenant-scoped task correlation, approval receipts, quorum evaluation, moderation decision persistence and audit provenance. The callback is a service assertion about Workflow lifecycle, never a human approval vote.

## Verification

Runtime tests cover unverified callback rejection before authorization/lookup and verified identity propagation. Existing application/PostgreSQL tests cover callback idempotency, version fencing, lifecycle transition checks, transactional outbox and decision replay. Tests and Maven reactor were not executed in this environment; no CI pass is claimed.
