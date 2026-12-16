# M8.8 — Public moderation enforcement

## Read-side policy

Moderation state is an enforcement boundary, not merely an audit record. Public reads must suppress content when either `moderation_hidden` or `moderation_spam_flagged` is true.

- `FeedbackRepository.findById` remains an internal/staff lookup. Its caller must authorize access.
- `FeedbackRepository.findPublicById` is the explicit public-safe lookup and applies tenant, hidden and spam predicates in one SQL query.
- `FeedbackCommentRepository.findByFeedback(..., PUBLIC, ...)` excludes comments that are hidden or spam-flagged and excludes all public comments when their parent Feedback item is hidden or spam-flagged.
- `INTERNAL` comments retain their explicit visibility path. This persistence filter does not grant staff access; application authorization remains mandatory.

A spam flag and a hidden flag are independent. Clearing a spam flag does not implicitly restore content that was separately hidden. Public reads therefore require both flags to be false.

## Security boundaries

Tenant ID is always part of the SQL predicate. No client-supplied tenant, actor or moderator value is introduced. Existing internal lookup methods are intentionally not redefined as public endpoints because the repository alone cannot establish host authorization.

No REST moderation endpoint is added in this milestone: the host Identity/Security principal and CDI authorization composition are not yet available as a verified contract. The application policy port remains the required authorization gate.

## Review boundary

Review records are engagement records linked to ratings, not children of Feedback aggregates. M8.8 does not expose Review moderation or infer ownership from tenant equality. A separate explicit review moderation ownership contract is still required.

## Verification

PostgreSQL integration tests now exercise public-safe Feedback lookup and comment listing against V9 moderation columns, including hidden and spam flags on both the comment and parent Feedback item. Tests have been added but were not executed in this environment; no Docker/Testcontainers or host-reactor success is claimed.
