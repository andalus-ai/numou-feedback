package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.ModerationAction;
import tech.kayys.numou.feedback.domain.moderation.ModerationReasonCode;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;

/** A host-authenticated moderation request; tenant and moderator must come from trusted context. */
public record RecordModerationDecisionCommand(
        TenantId tenantId,
        String moderatorId,
        FeedbackId feedbackId,
        ModerationTargetType targetType,
        String targetId,
        ModerationAction action,
        ModerationReasonCode reasonCode,
        long expectedResourceVersion,
        String idempotencyKey,
        Instant decidedAt) {}
