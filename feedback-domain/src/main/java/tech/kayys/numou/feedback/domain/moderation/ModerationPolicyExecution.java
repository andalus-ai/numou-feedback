package tech.kayys.numou.feedback.domain.moderation;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable, privacy-safe record of one evaluated policy execution. */
public record ModerationPolicyExecution(UUID executionId, TenantId tenantId, FeedbackId feedbackId,
        ModerationTargetType targetType, String targetId, String actorId,
        ModerationPolicyEvaluation evaluation, int requiredApprovals,
        long expectedResourceVersion, Instant evaluatedAt) {
    public ModerationPolicyExecution {
        Objects.requireNonNull(executionId, "executionId cannot be null");
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(feedbackId, "feedbackId cannot be null");
        Objects.requireNonNull(targetType, "targetType cannot be null");
        targetId = Objects.requireNonNull(targetId, "targetId cannot be null").trim();
        actorId = Objects.requireNonNull(actorId, "actorId cannot be null").trim();
        Objects.requireNonNull(evaluation, "evaluation cannot be null");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt cannot be null");
        if (targetId.isEmpty() || targetId.length() > 200) throw new IllegalArgumentException("targetId must contain 1..200 characters");
        if (actorId.isEmpty() || actorId.length() > 200) throw new IllegalArgumentException("actorId must contain 1..200 characters");
        if (targetType == ModerationTargetType.FEEDBACK && !feedbackId.toString().equals(targetId))
            throw new IllegalArgumentException("Feedback targetId must match feedbackId");
        if (evaluation.disposition() == ModerationPolicyDisposition.NO_MATCH)
            throw new IllegalArgumentException("NO_MATCH evaluations are not executable");
        if (requiredApprovals < 1 || requiredApprovals > 5) throw new IllegalArgumentException("requiredApprovals must be 1..5");
        if (expectedResourceVersion < 0) throw new IllegalArgumentException("expectedResourceVersion cannot be negative");
    }
}
