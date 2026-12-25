package tech.kayys.numou.feedback.application.command;

import java.util.Objects;
import java.util.UUID;

/** Tenant-scoped quorum snapshot derived from the immutable approval ledger. */
public record ModerationWorkflowApprovalSummary(
        UUID executionId, String initiatorActorId, int approvalsRequired,
        int approvalsReceived, int rejectionsReceived, String approvalSetFingerprint) {
    public ModerationWorkflowApprovalSummary {
        Objects.requireNonNull(executionId, "executionId cannot be null");
        Objects.requireNonNull(initiatorActorId, "initiatorActorId cannot be null");
        Objects.requireNonNull(approvalSetFingerprint, "approvalSetFingerprint cannot be null");
        if (approvalsRequired < 1 || approvalsRequired > 5
                || approvalsReceived < 0 || approvalsReceived > 100
                || rejectionsReceived < 0 || rejectionsReceived > 100)
            throw new IllegalArgumentException("Invalid moderation approval counts");
        if (!approvalSetFingerprint.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("approvalSetFingerprint must be lowercase SHA-256 hex");
    }
}
