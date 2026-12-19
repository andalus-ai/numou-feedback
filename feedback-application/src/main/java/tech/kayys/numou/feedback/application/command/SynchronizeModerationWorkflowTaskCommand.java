package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Callback context must be built by the trusted Workflow adapter after signature/authentication
 * verification. tenantId and workflowPrincipal are never copied from an untrusted callback body.
 */
public record SynchronizeModerationWorkflowTaskCommand(
        TenantId tenantId, String workflowPrincipal, UUID workflowTaskId, UUID callbackEventId,
        long workflowVersion, WorkflowTaskStatus status, Instant occurredAt) {
    public SynchronizeModerationWorkflowTaskCommand {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        workflowPrincipal = Objects.requireNonNull(workflowPrincipal, "workflowPrincipal cannot be null").trim();
        Objects.requireNonNull(workflowTaskId, "workflowTaskId cannot be null");
        Objects.requireNonNull(callbackEventId, "callbackEventId cannot be null");
        Objects.requireNonNull(status, "status cannot be null");
        Objects.requireNonNull(occurredAt, "occurredAt cannot be null");
        if (workflowPrincipal.isEmpty() || workflowPrincipal.length() > 200)
            throw new IllegalArgumentException("workflowPrincipal must contain 1..200 characters");
        if (workflowVersion < 1) throw new IllegalArgumentException("workflowVersion must be positive");
    }
}
