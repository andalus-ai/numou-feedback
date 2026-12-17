package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

/** Host-owned policy for viewing moderation audit history; independent from write permission. */
@FunctionalInterface
public interface ModerationHistoryAccessPolicy {
    boolean mayViewHistory(TenantId tenantId, String moderatorId, FeedbackId feedbackId);
}
