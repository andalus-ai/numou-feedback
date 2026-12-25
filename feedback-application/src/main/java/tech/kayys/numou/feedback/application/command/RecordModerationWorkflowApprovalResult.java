package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowApproval;
import java.util.Objects;

public record RecordModerationWorkflowApprovalResult(
        ModerationWorkflowApproval approval, ModerationWorkflowApprovalSummary summary, boolean replayed) {
    public RecordModerationWorkflowApprovalResult {
        Objects.requireNonNull(approval, "approval cannot be null");
        Objects.requireNonNull(summary, "summary cannot be null");
    }
}
