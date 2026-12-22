# M8.17 — Workflow task lifecycle synchronization

## Correlation and delivery recovery

When the M8.16 outbox handler calls Workflow's idempotent create-or-get operation, it records the returned task ID against the policy execution and source outbox event. If the response was lost, replay returns the same Workflow task and registration is idempotent. A callback arriving before the delivery worker has recorded the task is rejected as unknown; Workflow should retry the callback rather than accepting an uncorrelated task ID.

## Trusted callbacks

The Workflow adapter must authenticate/signature-verify callbacks and construct the command with tenant and principal from trusted integration context. Tenant and principal must never be copied from callback JSON. The application handler authorizes that principal for the tenant before repository access. The callback event ID is the Workflow producer's stable event ID; the fingerprint prevents reuse with altered content.

## Ordering and state machine

Task correlation starts at Workflow version 0 in CREATED state. Workflow versions are monotonically increasing per task; the first authenticated CREATED callback may advance the version without changing the state. Older or duplicate versions are recorded as stale/idempotent and cannot roll state backwards. Valid transitions are CREATED to IN_PROGRESS or a terminal state, then IN_PROGRESS to a terminal state. Terminal states cannot reopen. Reuse of a callback event ID with a different fingerprint is rejected.

## Transactional synchronization

The PostgreSQL adapter locks the tenant-scoped task row, records callback receipt, advances the task projection and emits a privacy-safe `feedback.moderation-workflow-status-changed.v1` outbox event in one transaction. No Feedback content, respondent answers or actor PII is included.

Workflow approval/rejection is lifecycle information only in this milestone. It does not automatically unhide, delete, re-publish or otherwise mutate Feedback content. Any resulting moderation decision must go through the existing authorized moderation decision/policy execution path.

## Operational boundary

The host owns callback transport, signature validation, principal mapping and retry. This module supplies the authorization port and application handler; it does not expose an unauthenticated REST callback. Callback receipt and task correlation are tenant-scoped and append-only.
