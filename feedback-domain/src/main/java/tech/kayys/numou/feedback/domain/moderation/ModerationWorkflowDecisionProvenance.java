package tech.kayys.numou.feedback.domain.moderation;

import java.util.Objects;
import java.util.UUID;

/** Privacy-safe proof of the distinct human vote set used to authorize a Workflow decision. */
public record ModerationWorkflowDecisionProvenance(
        UUID executionId, int approvalsReceived, int rejectionsReceived,
        int approvalsRequired, String approvalSetFingerprint) {
    public ModerationWorkflowDecisionProvenance {
        Objects.requireNonNull(executionId, "executionId cannot be null");
        Objects.requireNonNull(approvalSetFingerprint, "approvalSetFingerprint cannot be null");
        if (approvalsRequired < 1 || approvalsRequired > 5)
            throw new IllegalArgumentException("approvalsRequired must be 1..5");
        if (approvalsReceived < 0 || approvalsReceived > 100
                || rejectionsReceived < 0 || rejectionsReceived > 100)
            throw new IllegalArgumentException("approval and rejection counts must be 0..100");
        if (!approvalSetFingerprint.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("approvalSetFingerprint must be lowercase SHA-256 hex");
    }
}
