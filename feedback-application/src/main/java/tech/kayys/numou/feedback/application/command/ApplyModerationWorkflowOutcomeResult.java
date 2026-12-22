package tech.kayys.numou.feedback.application.command;

import java.util.Objects;
import java.util.Optional;

/** Result of synchronizing a Workflow callback and, when configured, applying its moderation decision. */
public record ApplyModerationWorkflowOutcomeResult(
        ModerationWorkflowTaskSyncResult workflow,
        Optional<RecordModerationDecisionResult> decision,
        Outcome outcome) {
    public enum Outcome { APPLIED, REPLAYED, STALE, LIFECYCLE_ONLY, NO_DECISION }
    public ApplyModerationWorkflowOutcomeResult {
        Objects.requireNonNull(workflow, "workflow cannot be null");
        decision = Objects.requireNonNull(decision, "decision cannot be null");
        Objects.requireNonNull(outcome, "outcome cannot be null");
    }
}
