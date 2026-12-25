package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;

/** Host-authenticated moderation request; tenant and moderator originate from trusted context. */
public record RecordModerationDecisionCommand(
        TenantId tenantId, String moderatorId, FeedbackId feedbackId,
        ModerationTargetType targetType, String targetId, ModerationAction action,
        ModerationReasonCode reasonCode, long expectedResourceVersion,
        String idempotencyKey, Instant decidedAt, ModerationPolicyEvaluation policyEvaluation,
        ModerationWorkflowDecisionProvenance workflowProvenance) {
    public RecordModerationDecisionCommand(TenantId tenantId, String moderatorId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId, ModerationAction action,
            ModerationReasonCode reasonCode, long expectedResourceVersion, String idempotencyKey, Instant decidedAt) {
        this(tenantId, moderatorId, feedbackId, targetType, targetId, action, reasonCode,
                expectedResourceVersion, idempotencyKey, decidedAt, null, null);
    }
    public RecordModerationDecisionCommand(TenantId tenantId, String moderatorId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId, ModerationAction action,
            ModerationReasonCode reasonCode, long expectedResourceVersion, String idempotencyKey,
            Instant decidedAt, ModerationPolicyEvaluation policyEvaluation) {
        this(tenantId, moderatorId, feedbackId, targetType, targetId, action, reasonCode,
                expectedResourceVersion, idempotencyKey, decidedAt, policyEvaluation, null);
    }
}
