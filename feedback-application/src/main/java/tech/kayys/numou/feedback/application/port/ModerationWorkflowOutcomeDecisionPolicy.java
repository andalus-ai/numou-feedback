package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.SynchronizeModerationWorkflowTaskCommand;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionCommand;
import java.util.Optional;

/**
 * Host-owned mapping from a verified terminal Workflow outcome to an authorized human moderation
 * decision. Implementations must resolve the task's tenant-scoped execution/correlation, verify
 * the required approval quorum and approver identity, and derive the target and expected resource
 * version from persisted Feedback execution state (never callback JSON). Return empty when the
 * workflow outcome is informational and must not change moderation state.
 */
@FunctionalInterface
public interface ModerationWorkflowOutcomeDecisionPolicy {
    Optional<RecordModerationDecisionCommand> resolveDecision(
            SynchronizeModerationWorkflowTaskCommand callback);
}
