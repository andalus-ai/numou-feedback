package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.FeedbackLifecycleAction;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

/**
 * Host-owned authorization boundary. Implementations must resolve actor permissions
 * from the authenticated principal and must not authorize by ID possession alone.
 */
@FunctionalInterface
public interface FeedbackLifecycleAccessPolicy {
    boolean mayManage(TenantId tenantId, String actorId, FeedbackId feedbackId,
                      FeedbackLifecycleAction action);
}
