package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

/** Host authorization for trusted classifier/service-initiated policy execution. */
@FunctionalInterface
public interface ModerationPolicyExecutionAccessPolicy {
    boolean mayExecute(TenantId tenantId, String actorId, FeedbackId feedbackId,
            ModerationTargetType targetType, String targetId);
}
