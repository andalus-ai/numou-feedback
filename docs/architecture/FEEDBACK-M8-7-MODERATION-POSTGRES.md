# M8.7 — PostgreSQL moderation persistence

## Schema

V9 adds moderation state/version columns to Feedback items and comments; an append-only decision history; and tenant-scoped idempotency records. The decision table references its parent Feedback through the tenant-aware composite foreign key. A database trigger rejects update/delete of historical decisions.

## Transaction

`PostgresModerationDecisionRepository` uses one JDBC transaction to:

1. resolve and lock the exact tenant-scoped target (comments are additionally constrained by parent Feedback);
2. compare `moderation_version` to the command's expected version;
3. update hidden/spam flags and increment the target version;
4. append the immutable decision;
5. insert a privacy-safe event into `feedback_outbox`;
6. persist the tenant-scoped idempotency mapping;
7. commit all changes together.

A failed version check or any later insert failure rolls back the entire transaction.

## Privacy

The outbox contains decision/Feedback/target identifiers, action, reason code and resulting resource version only. It does not contain content, respondent answers, tokens or moderator personal data.

## Versioning

Moderation has a dedicated `moderation_version` on each target rather than reusing Feedback's lifecycle version. This prevents moderation concurrency from silently colliding with independent lifecycle changes.

## Verification

The migration is append-only (V9). This slice has not yet been exercised against PostgreSQL/Testcontainers or the full host reactor. The next verification slice should cover every target kind, tenant/parent isolation, concurrent expected-version conflicts, idempotency key reuse, trigger-enforced immutability and rollback when outbox insertion fails.

## Review boundary

The existing review table is an engagement/review record linked to a rating, not a child of a Feedback aggregate. The current moderation command requires a parent Feedback ID, so the PostgreSQL adapter explicitly rejects REVIEW targets until a reviewed ownership/authorization contract is introduced. It does not infer ownership from tenant equality alone.
