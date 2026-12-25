package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowApprovalVote;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Tenant and approver are populated by the authenticated host adapter, never request JSON. */
public record RecordModerationWorkflowApprovalCommand(
        TenantId tenantId, UUID workflowTaskId, FeedbackActor approver,
        ModerationWorkflowApprovalVote vote, String idempotencyKey, Instant occurredAt) {
    public RecordModerationWorkflowApprovalCommand {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(workflowTaskId, "workflowTaskId cannot be null");
        Objects.requireNonNull(approver, "approver cannot be null");
        Objects.requireNonNull(vote, "vote cannot be null");
        Objects.requireNonNull(occurredAt, "occurredAt cannot be null");
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.trim().length() > 200)
            throw new IllegalArgumentException("idempotencyKey must contain 1..200 characters");
        idempotencyKey = idempotencyKey.trim();
    }
}
