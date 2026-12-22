package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;

/** Internal command; scope, score, tenant and actor must be populated by trusted host services. */
public record ExecuteModerationPolicyCommand(TenantId tenantId, String actorId, FeedbackId feedbackId,
        ModerationTargetType targetType, String targetId, String trustedGroupId, String trustedContentType,
        int riskScore, int confidenceBasisPoints, long expectedResourceVersion,
        String idempotencyKey, Instant evaluatedAt) { }
