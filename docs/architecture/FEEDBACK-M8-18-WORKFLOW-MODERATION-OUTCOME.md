# M8.18 — Workflow outcome to moderation decision

## Scope

M8.18 adds an application-level bridge from a verified terminal Workflow callback to Feedback's existing moderation decision use case. It does not create a second moderation engine or let Workflow callbacks write target state directly.

## Orchestration

The host routes authenticated callbacks through `ApplyModerationWorkflowOutcomeHandler`, not by independently invoking lifecycle synchronization and then attempting a decision. The composite handler:

1. Calls `SynchronizeModerationWorkflowTaskHandler`, preserving its callback authorization, tenant fencing, fingerprinting, version ordering and transactional status outbox.
2. Ignores stale callbacks and non-decision lifecycle states.
3. Resolves only APPROVED or REJECTED outcomes through the host-owned `ModerationWorkflowOutcomeDecisionPolicy`.
4. Sends the returned command through `RecordModerationDecisionHandler`, which rechecks moderation authorization and delegates to the existing atomic decision repository.
5. Requires tenant equality, the verified callback timestamp and the deterministic `workflow-outcome:<callback-event-id>` idempotency key.

The decision policy must resolve the callback's task to its persisted tenant-scoped Feedback execution, verify the configured approval quorum and authenticated human approver, and derive Feedback ID, target type/ID, expected target version and policy provenance from persisted execution data. It must never trust target identifiers, actor identity, approval counts or decision instructions from callback JSON. Return empty when the Workflow result is informational and must not mutate moderation state.

## Failure and replay

Lifecycle synchronization and moderation decision persistence are two separate local transactions. If the process fails after lifecycle commit but before decision commit, the same callback can be replayed: lifecycle returns REPLAYED and the composite handler resolves the decision again. The decision's callback-scoped idempotency key prevents duplicate target mutation. A conflicting idempotency fingerprint or stale target version fails closed. Hosts must retry delivery until the decision use case completes or an operational dead-letter policy takes over.

## Safety boundaries

- Only APPROVED and REJECTED are decision-bearing states. CANCELLED and FAILED remain lifecycle outcomes.
- No default mapping from APPROVED/REJECTED to HIDE/RESTORE is hard-coded. The host policy must explicitly determine whether a decision exists and what action/reason is appropriate.
- The existing moderation access policy is always re-evaluated by `RecordModerationDecisionHandler`; Workflow service identity alone is not moderator authorization.
- Review targets remain unsupported until the explicit ownership contract exists.
- No callback body, Feedback text, respondent answers or personal data is added to the status or decision outbox payload by this bridge.
- The host remains responsible for callback authentication/signature verification, trusted tenant/principal resolution, approval policy and wiring.

## Verification

Application tests cover approved outcome delegation, callback-scoped idempotency, and suppression of non-terminal/stale callbacks. Tests are authored but not executed as part of this change.
