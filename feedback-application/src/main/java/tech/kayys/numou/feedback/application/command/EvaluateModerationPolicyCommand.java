package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;

/**
 * Internal command only. Scope metadata and classifier scores must come from trusted
 * host-owned Feedback metadata and moderation infrastructure, never an HTTP request.
 */
public record EvaluateModerationPolicyCommand(TenantId tenantId, String trustedGroupId,
        String trustedContentType, ModerationTargetType targetType, int riskScore,
        int confidenceBasisPoints, Instant evaluatedAt) { }
