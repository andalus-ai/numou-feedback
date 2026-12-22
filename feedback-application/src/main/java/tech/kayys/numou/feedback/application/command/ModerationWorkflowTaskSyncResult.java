package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;
import java.util.Objects;
import java.util.UUID;

/** Status/version describe the callback; outcome indicates whether it advanced the stored projection. */
public record ModerationWorkflowTaskSyncResult(
        UUID workflowTaskId, WorkflowTaskStatus status, long workflowVersion, Outcome outcome) {
    public enum Outcome { APPLIED, REPLAYED, STALE }
    public ModerationWorkflowTaskSyncResult {
        Objects.requireNonNull(workflowTaskId, "workflowTaskId cannot be null");
        Objects.requireNonNull(status, "status cannot be null");
        Objects.requireNonNull(outcome, "outcome cannot be null");
        if (workflowVersion < 1) throw new IllegalArgumentException("workflowVersion must be positive");
    }
}
