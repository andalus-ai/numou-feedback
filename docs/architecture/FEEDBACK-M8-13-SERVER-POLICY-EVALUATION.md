# M8.13 — Server-side moderation policy selection and evaluation

## Scope

This milestone introduces the application boundary that selects the current tenant-owned policy revision for a moderation target and evaluates trusted moderation signals against it. It does not execute moderation state changes or call Workflow.

## Trusted inputs

`EvaluateModerationPolicyCommand` is an internal application command, not an HTTP request DTO. Its tenant ID must come from the authenticated host tenant context. Group and content type must come from persisted Feedback metadata or a host-owned resolver. Risk and confidence scores must come from the trusted moderation/classification pipeline. Never map these values directly from public client input.

The command intentionally excludes submitted text, survey answers, respondent identity and classifier explanations.

## Selection

The PostgreSQL adapter joins each policy pointer to its current immutable revision and constrains every query by tenant, enabled state, target type, group/content scope and effective period. It returns only current revisions. Group and content type comparisons are case-insensitive for content type and exact for group ID.

The application handler applies deterministic specificity:
- exact group + exact content type outranks either single-scope policy;
- either single-scope policy outranks an unscoped policy;
- equal-specificity matches are rejected as ambiguous rather than silently choosing one.

No matching policy returns an empty evaluation. The selected revision's ID and version are carried into the evaluation result, which is the provenance used by the M8.12 decision persistence contract.

## Deliberate side-effect boundary

This handler only selects and evaluates. AUTO_HIDE does not hide content here; ESCALATE does not call Workflow here; MANUAL_REVIEW does not mutate state. These actions require separate authorization and atomic decision/outbox handling. In particular, remote Workflow calls must not occur before a durable transactional outbox record exists.

Review-target execution remains blocked pending an explicit Feedback-to-review ownership contract.

## Verification

Unit tests cover most-specific selection, no-match, ambiguous policies and score validation before persistence access. PostgreSQL tests cover tenant/scope/effective-period filtering and specificity ordering. Tests are authored but have not been executed in this environment.
