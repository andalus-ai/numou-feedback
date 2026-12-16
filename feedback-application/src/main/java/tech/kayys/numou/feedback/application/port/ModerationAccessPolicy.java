package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.ModerationAction;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

/**
 * Host-owned authorization policy. Implementations must resolve grants from the authenticated
 * principal and enforce tenant membership; possession of moderatorId is never authorization.
 */
@FunctionalInterface
public interface ModerationAccessPolicy {
    boolean mayModerate(TenantId tenantId, String moderatorId, FeedbackId feedbackId,
                        ModerationTargetType targetType, String targetId, ModerationAction action);
}
