# M8.16 — Workflow outbox delivery and reconciliation

## Reuse the existing outbox

This milestone uses the existing `feedback_outbox`, `FeedbackOutboxStore` lease protocol and V4 lease/dead-letter columns. It adds no second queue, delivery table or migration. `claimPending` commits a lease before any downstream call; handlers run outside the database transaction.

## Workflow idempotency and response-loss recovery

Only `feedback.moderation-escalation-requested.v1` and `feedback.moderation-review-requested.v1` are routed to Workflow. The existing AUTO_HIDE `feedback.moderation-decision-recorded.v2` event is not sent to Workflow.

The host implements `ModerationWorkflowDeliveryPort.createOrGetTask`. Its contract requires an atomic create-or-get keyed by the outbox event ID, scoped by tenant. This stable key handles both ordinary retries and the ambiguous case where Workflow creates a task but its response is lost. A subsequent delivery returns the existing task rather than creating a duplicate. The event ID is the correlation/idempotency key; the tenant comes from the claimed outbox row, not the JSON payload.

The Workflow handler forwards only the already privacy-safe payload written by M8.15. It must not enrich it with Feedback body, respondent answers, actor PII or invitation secrets. Workflow must validate tenant scope and retain event ID as its external idempotency key.

## Retry, lease and dead-letter behavior

The dispatcher acknowledges an event only after the handler returns successfully. A failed call records a bounded exponential retry time and a sanitized exception class, never the exception message. The existing lease token fences stale workers; lease expiry allows another worker to recover an abandoned event. The configured maximum attempt count uses the existing dead-letter column.

A crash or lost response after Workflow accepted the task is recovered by replaying the same event ID through create-or-get. Unsupported event types fail visibly and eventually dead-letter rather than being silently discarded.

## Operations and composition

The dispatcher is deliberately host-scheduled through `dispatchBatch`; this capability does not assume a scheduler extension or introduce a hidden thread. Hosts should run bounded batches with a lease longer than their expected downstream timeout, configure maximum attempts and retry bounds, and monitor claimed/delivered/retried/dead-lettered counts and delivery latency. Metrics must use event type as a bounded dimension and must not label tenant, Feedback or event identifiers.

No remote Workflow call occurs in the policy execution transaction. No public REST endpoint or new migration is required.
