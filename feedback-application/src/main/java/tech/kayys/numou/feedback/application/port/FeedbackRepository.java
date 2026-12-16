package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.FeedbackLifecycleResult;
import tech.kayys.numou.feedback.domain.Feedback;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.util.Optional;

/** Capability-owned persistence port; adapters must enforce tenant scope in SQL. */
public interface FeedbackRepository {
    /** Atomically stores the aggregate, submission idempotency mapping and initial events. */
    FeedbackId save(Feedback feedback, String idempotencyKey);

    /** Internal/staff lookup. Callers must authorize access before using this method. */
    Optional<Feedback> findById(TenantId tenantId, FeedbackId feedbackId);

    /**
     * Public-safe lookup. Adapters must suppress feedback marked hidden or spam,
     * and must enforce tenant scope in the same SQL statement.
     */
    Optional<Feedback> findPublicById(TenantId tenantId, FeedbackId feedbackId);

    /** Looks up a prior lifecycle outcome; a mismatched fingerprint must be rejected. */
    Optional<FeedbackLifecycleResult> findLifecycleResult(
            TenantId tenantId, String idempotencyKey, String requestHash);

    /**
     * Compare-and-set update plus lifecycle idempotency and outbox persistence in one transaction.
     * expectedVersion is the version observed by the caller before applying the command.
     */
    FeedbackLifecycleResult updateLifecycle(
            Feedback feedback, int expectedVersion, String idempotencyKey, String requestHash);
}