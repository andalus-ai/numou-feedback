# M8.19 — Human Workflow approval quorum and decision provenance

## Scope

M8.19 makes the human approval contract behind M8.18 explicit. Feedback stores an append-only approval ledger and enforces the persisted quorum before an APPROVED/REJECTED Workflow outcome can reach the existing moderation decision handler. Workflow remains the owner of task assignment, deadlines and orchestration; Feedback owns the moderation-specific human vote audit and its decision provenance.

## Approval recording

- The host builds \`RecordModerationWorkflowApprovalCommand\` from authenticated tenant and human-principal context.
- \`RecordModerationWorkflowApprovalHandler\` invokes \`ModerationWorkflowApprovalAccessPolicy\` before any task or approval repository lookup.
- PostgreSQL locks the tenant-scoped Workflow task row, permits votes only while the task is CREATED/IN_PROGRESS, and rejects the execution initiator's self-approval.
- Each human principal may cast exactly one immutable APPROVE or REJECT vote per execution. Replays with the same tenant-scoped idempotency key and fingerprint return the original receipt; conflicting reuse fails.
- Approval receipt, idempotency mapping and \`feedback.moderation-workflow-approval-recorded.v1\` outbox event commit in one transaction.
- The ledger is bounded to 100 votes per execution; the policy's required approval threshold remains 1..5.

## Quorum enforcement

\`ApplyModerationWorkflowOutcomeHandler\` now requires a \`ModerationWorkflowApprovalRepository\` and always wraps the host-owned action mapper with \`QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy\`.

- APPROVED requires at least the execution's configured number of distinct APPROVE votes and zero REJECT votes.
- REJECTED requires at least one persisted human REJECT vote.
- Missing approval context or insufficient votes fails closed before the host action mapper can create a decision.
- The host mapper still chooses the moderation action/reason from trusted persisted execution context. No automatic HIDE/RESTORE mapping is introduced.

## Decision provenance

A successful decision carries \`ModerationWorkflowDecisionProvenance\`: Workflow execution ID, approval and required counts, and a SHA-256 digest over the immutable approval receipt IDs/votes. The provenance is included in the decision idempotency fingerprint, stored on the immutable moderation decision, returned by moderation history, and included in the privacy-safe v2 decision outbox event. Individual approver identifiers remain in the restricted approval ledger and are not copied into outbox payloads.

Migration \`V14__moderation_workflow_approval_quorum.sql\` creates the immutable approval ledger and adds nullable Workflow provenance columns to moderation decisions, preserving existing manual/policy decision compatibility.

## Host integration

The host must:
1. authenticate the human principal and derive tenant/actor from trusted context;
2. implement \`ModerationWorkflowApprovalAccessPolicy\` and compose the approval repository/handler;
3. record each human vote using the authenticated principal;
4. supply the host-owned moderation action mapper to \`ApplyModerationWorkflowOutcomeHandler\`, alongside the approval repository;
5. ensure callback delivery retries after quorum enforcement failures and surface terminal dead-letter/operational alerts.

Approval history reads must be separately authorized by the host before calling the tenant-scoped repository query.

## Verification

Application tests cover authorization-before-lookup, quorum enforcement, provenance attachment and fail-closed behavior. PostgreSQL Testcontainers coverage exercises the full ordered migration chain, distinct voters, idempotency, initiator self-approval rejection, audit history and decision provenance. Tests are authored; execution/CI status must be checked separately.
