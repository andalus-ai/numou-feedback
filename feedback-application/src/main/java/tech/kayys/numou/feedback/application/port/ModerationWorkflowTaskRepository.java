package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.ModerationWorkflowTaskSyncResult;
import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.UUID;

/** Tenant-scoped task correlation and append-only callback synchronization boundary. */
public interface ModerationWorkflowTaskRepository {
    void registerAcceptedTask(TenantId tenantId, UUID executionId, UUID sourceEventId,
            UUID workflowTaskId, Instant acceptedAt);

    ModerationWorkflowTaskSyncResult applyCallback(TenantId tenantId, UUID workflowTaskId,
            UUID callbackEventId, long workflowVersion, WorkflowTaskStatus status,
            Instant occurredAt, String requestFingerprint);
}
