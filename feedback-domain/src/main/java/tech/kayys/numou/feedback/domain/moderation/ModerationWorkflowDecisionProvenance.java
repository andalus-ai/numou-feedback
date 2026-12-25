package tech.kayys.numou.feedback.domain.moderation;

import java.util.Objects;
import java.util.UUID;

/** Privacy-safe proof of the distinct approval set used to authorize a Workflow decision. */
public record ModerationWorkflowDecisionProvenance(
        UUID executionId, int approvalsReceived, int approvalsRequired, String approvalSetFingerprint) {
    public ModerationWorkflowDecisionProvenance {
        Objects.requireNonNull(executionId, "executionId cannot be null");
        Objects.requireNonNull(approvalSetFingerprint, "approvalSetFingerprint cannot be null");
        if (approvalsRequired < 1 || approvalsRequired > 5)
            throw new IllegalArgumentException("approvalsRequired must be 1..5");
        if (approvalsReceived < approvalsRequired || approvalsReceived > 5)
            throw new IllegalArgumentException("approvalsReceived must satisfy the quorum and be <= 5");
        if (!approvalSetFingerprint.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("approvalSetFingerprint must be lowercase SHA-256 hex");
    }
}
