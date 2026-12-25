package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.UUID;

/** Host-owned authorization; implementations must check permission before task/approval lookup. */
@FunctionalInterface
public interface ModerationWorkflowApprovalAccessPolicy {
    boolean mayApprove(TenantId tenantId, FeedbackActor approver, UUID workflowTaskId);
}
