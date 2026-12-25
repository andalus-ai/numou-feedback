package tech.kayys.numou.feedback.domain.moderation;

import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Append-only, privacy-minimal approval receipt for a tenant-scoped Workflow task. */
public record ModerationWorkflowApproval(
        UUID approvalId, TenantId tenantId, UUID executionId, UUID workflowTaskId,
        FeedbackActor approver, ModerationWorkflowApprovalVote vote, Instant occurredAt) {
    public ModerationWorkflowApproval {
        Objects.requireNonNull(approvalId, "approvalId cannot be null");
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(executionId, "executionId cannot be null");
        Objects.requireNonNull(workflowTaskId, "workflowTaskId cannot be null");
        Objects.requireNonNull(approver, "approver cannot be null");
        Objects.requireNonNull(vote, "vote cannot be null");
        Objects.requireNonNull(occurredAt, "occurredAt cannot be null");
    }
}
