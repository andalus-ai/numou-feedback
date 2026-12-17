package tech.kayys.numou.feedback.application.query;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

/** Tenant and moderator are populated from the authenticated host context, never request JSON. */
public record ListModerationHistoryQuery(TenantId tenantId, String moderatorId,
                                         FeedbackId feedbackId, int limit, int offset) {}
