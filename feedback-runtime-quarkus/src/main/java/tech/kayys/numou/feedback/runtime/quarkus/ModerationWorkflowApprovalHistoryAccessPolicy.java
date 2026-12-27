package tech.kayys.numou.feedback.runtime.quarkus;

import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.UUID;

/** Host-owned, independent authorization for reading human approval audit history. */
@FunctionalInterface
public interface ModerationWorkflowApprovalHistoryAccessPolicy {
    boolean mayRead(TenantId tenantId, FeedbackActor reader, UUID workflowTaskId);
}
