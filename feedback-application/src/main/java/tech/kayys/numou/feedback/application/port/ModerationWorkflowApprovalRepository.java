package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.ModerationWorkflowApprovalSummary;
import tech.kayys.numou.feedback.application.command.RecordModerationWorkflowApprovalResult;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowApprovalVote;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Atomic, append-only, tenant-scoped Workflow approval ledger. */
public interface ModerationWorkflowApprovalRepository {
    RecordModerationWorkflowApprovalResult recordAtomically(
            TenantId tenantId, UUID workflowTaskId, FeedbackActor approver,
            ModerationWorkflowApprovalVote vote, Instant occurredAt,
            String idempotencyKey, String requestFingerprint);
    Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId tenantId, UUID workflowTaskId);
}
