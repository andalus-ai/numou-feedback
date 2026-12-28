# M8.20 — Quarkus human Workflow approval runtime

## Scope

This milestone exposes the M8.19 approval ledger through the optional Quarkus runtime. Feedback owns the immutable human vote receipts and their audit history; Workflow continues to own assignment, deadlines, task lifecycle and callback delivery.

## HTTP contract

- `POST /api/v1/feedback/workflow-tasks/{workflowTaskId}/approvals`
  - Requires an authenticated Quarkus identity and `Idempotency-Key`.
  - Body contains only `vote` (`APPROVE` or `REJECT`).
  - Tenant, actor ID and actor type are derived from `FeedbackModerationRequestContext`; the endpoint accepts only the canonical `user` actor type.
  - `201` records a new vote; `200` is an idempotent replay.
- `GET /api/v1/feedback/workflow-tasks/{workflowTaskId}/approvals?limit=25&offset=0`
  - Uses `ModerationWorkflowApprovalHistoryAccessPolicy`, distinct from the vote permission.
  - Authorizes before either summary or history repository access.
  - Returns a bounded page plus quorum summary.

Both endpoints return `Cache-Control: no-store, private`, `Pragma: no-cache`, and `X-Content-Type-Options: nosniff`.

## Required host composition

Replace the deny-by-default beans with host-owned implementations:

1. `FeedbackModerationRequestContext`: resolve tenant from the active trusted tenant context and actor ID/type from the authenticated principal. Do not read tenant or actor from headers or request JSON. Return actor type `user` only for verified human users; service identities must use a different type and cannot cast votes.
2. `ModerationWorkflowApprovalAccessPolicy`: check the tenant-scoped task permission and the human user's moderation approval role. The application handler invokes this policy before the approval repository.
3. `ModerationWorkflowApprovalHistoryAccessPolicy`: independently authorize audit-history reads. Do not assume that a user who may vote can read all approver identities/history.
4. Configure the PostgreSQL DataSource and apply the complete ordered migration chain through V14.

The default policies deny access. A host that does not explicitly provide these policies cannot record votes or read approval history.

## Security and lifecycle invariants

- Workflow service callbacks are not human votes. A callback must never synthesize an approval receipt.
- The approval handler retains the M8.19 initiator self-approval, distinct-human, tenant, idempotency and immutable-ledger checks.
- The runtime never accepts a tenant, approver ID, approver type, execution ID, quorum, or approval count from the client.
- Approval history is independently authorized and tenant-scoped.
- This milestone does not implement a public Workflow callback endpoint or a host-specific outcome mapper. The host must continue to authenticate Workflow callbacks and route terminal outcomes through `ApplyModerationWorkflowOutcomeHandler`, with the persisted approval repository supplied to its constructor. Callback-to-action mapping remains host-owned and must resolve persisted execution state rather than infer moderation actions from status alone.
- No synchronous Workflow calls are added.

## Verification

Unit tests cover trusted-context mapping, non-human principal rejection, no-store responses, and authorization-before-history-lookup. PostgreSQL transaction and quorum behavior remains covered by the M8.19 adapter tests. Run the runtime module and full host reactor in the host checkout; a passing build is not claimed by this source-only change.
