package tech.kayys.numou.feedback.domain.moderation;

import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable moderation audit decision with optional policy and Workflow approval provenance. */
public record ModerationDecision(
        UUID decisionId, TenantId tenantId, FeedbackId feedbackId,
        ModerationTargetType targetType, String targetId, ModerationAction action,
        ModerationReasonCode reasonCode, FeedbackActor moderator, Instant decidedAt,
        long expectedResourceVersion, ModerationPolicyEvaluation policyEvaluation,
        ModerationWorkflowDecisionProvenance workflowProvenance) {

    public ModerationDecision(UUID decisionId, TenantId tenantId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId, ModerationAction action,
            ModerationReasonCode reasonCode, FeedbackActor moderator, Instant decidedAt,
            long expectedResourceVersion) {
        this(decisionId, tenantId, feedbackId, targetType, targetId, action, reasonCode,
                moderator, decidedAt, expectedResourceVersion, null, null);
    }
    public ModerationDecision(UUID decisionId, TenantId tenantId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId, ModerationAction action,
            ModerationReasonCode reasonCode, FeedbackActor moderator, Instant decidedAt,
            long expectedResourceVersion, ModerationPolicyEvaluation policyEvaluation) {
        this(decisionId, tenantId, feedbackId, targetType, targetId, action, reasonCode,
                moderator, decidedAt, expectedResourceVersion, policyEvaluation, null);
    }

    public ModerationDecision {
        Objects.requireNonNull(decisionId, "decisionId cannot be null");
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(feedbackId, "feedbackId cannot be null");
        Objects.requireNonNull(targetType, "targetType cannot be null");
        Objects.requireNonNull(action, "action cannot be null");
        Objects.requireNonNull(reasonCode, "reasonCode cannot be null");
        Objects.requireNonNull(moderator, "moderator cannot be null");
        Objects.requireNonNull(decidedAt, "decidedAt cannot be null");
        targetId = Objects.requireNonNull(targetId, "targetId cannot be null").trim();
        if (targetId.isEmpty() || targetId.length() > 200)
            throw new IllegalArgumentException("targetId must contain 1-200 characters");
        if (targetType == ModerationTargetType.FEEDBACK && !feedbackId.toString().equals(targetId))
            throw new IllegalArgumentException("Feedback targetId must match feedbackId");
        if (expectedResourceVersion < 0)
            throw new IllegalArgumentException("expectedResourceVersion cannot be negative");
        if (action == ModerationAction.RESTORE_CONTENT && reasonCode != ModerationReasonCode.FALSE_POSITIVE)
            throw new IllegalArgumentException("Restoring content requires FALSE_POSITIVE reason");
        if (action == ModerationAction.CLEAR_SPAM_FLAG && reasonCode != ModerationReasonCode.FALSE_POSITIVE)
            throw new IllegalArgumentException("Clearing a spam flag requires FALSE_POSITIVE reason");
        if (policyEvaluation != null && policyEvaluation.disposition() == ModerationPolicyDisposition.AUTO_HIDE
                && action != ModerationAction.HIDE_CONTENT)
            throw new IllegalArgumentException("AUTO_HIDE policy evaluation must result in HIDE_CONTENT");
    }

    public static ModerationDecision record(TenantId tenantId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId, ModerationAction action,
            ModerationReasonCode reasonCode, FeedbackActor moderator, Instant decidedAt,
            long expectedResourceVersion) {
        return record(tenantId, feedbackId, targetType, targetId, action, reasonCode,
                moderator, decidedAt, expectedResourceVersion, null, null);
    }
    public static ModerationDecision record(TenantId tenantId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId, ModerationAction action,
            ModerationReasonCode reasonCode, FeedbackActor moderator, Instant decidedAt,
            long expectedResourceVersion, ModerationPolicyEvaluation policyEvaluation) {
        return record(tenantId, feedbackId, targetType, targetId, action, reasonCode,
                moderator, decidedAt, expectedResourceVersion, policyEvaluation, null);
    }
    public static ModerationDecision record(TenantId tenantId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId, ModerationAction action,
            ModerationReasonCode reasonCode, FeedbackActor moderator, Instant decidedAt,
            long expectedResourceVersion, ModerationPolicyEvaluation policyEvaluation,
            ModerationWorkflowDecisionProvenance workflowProvenance) {
        return new ModerationDecision(UUID.randomUUID(), tenantId, feedbackId, targetType,
                targetId, action, reasonCode, moderator, decidedAt, expectedResourceVersion,
                policyEvaluation, workflowProvenance);
    }
}
