package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.RecordModerationDecisionResult;
import tech.kayys.numou.feedback.domain.moderation.ModerationDecision;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * Atomic moderation persistence boundary.
 *
 * Implementations must tenant-scope every lookup and write, enforce the expected target version,
 * append the immutable decision, apply the target visibility/spam-state transition, and persist
 * the corresponding privacy-safe outbox event and idempotency mapping in one transaction.
 * A stale target version must fail without writing any of those records. Reusing a key with a
 * different fingerprint must be rejected. Decisions are append-only; corrections are new decisions.
 */
public interface ModerationDecisionRepository {
    Optional<RecordModerationDecisionResult> findResult(
            TenantId tenantId, String idempotencyKey, String requestFingerprint);

    RecordModerationDecisionResult recordAtomically(
            ModerationDecision decision, String idempotencyKey, String requestFingerprint);

    /** Returns newest-first audit decisions for one Feedback aggregate, scoped to tenant. */
    List<ModerationDecision> findHistory(TenantId tenantId, tech.kayys.numou.feedback.domain.FeedbackId feedbackId,
                                         int limit, int offset);
}