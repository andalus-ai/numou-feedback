package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.RecordModerationDecisionCommand;
import tech.kayys.numou.feedback.application.command.SynchronizeModerationWorkflowTaskCommand;
import tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowDecisionProvenance;
import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;
import java.util.Objects;
import java.util.Optional;

/**
 * Enforces persisted human quorum before delegating the host's action mapping. The approval ledger,
 * not callback payload or Workflow service identity, is the authority for the human approval count.
 */
public final class QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy
        implements ModerationWorkflowOutcomeDecisionPolicy {
    private final ModerationWorkflowOutcomeDecisionPolicy delegate;
    private final ModerationWorkflowApprovalRepository approvals;

    public QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy(
            ModerationWorkflowOutcomeDecisionPolicy delegate, ModerationWorkflowApprovalRepository approvals) {
        this.delegate = Objects.requireNonNull(delegate, "delegate cannot be null");
        this.approvals = Objects.requireNonNull(approvals, "approvals cannot be null");
    }

    @Override
    public Optional<RecordModerationDecisionCommand> resolveDecision(
            SynchronizeModerationWorkflowTaskCommand callback) {
        var summary = approvals.findSummary(callback.tenantId(), callback.workflowTaskId())
                .orElseThrow(() -> new SecurityException("Workflow task has no persisted approval context"));
        if (callback.status() == WorkflowTaskStatus.APPROVED) {
            if (summary.approvalsReceived() < summary.approvalsRequired() || summary.rejectionsReceived() > 0)
                throw new SecurityException("Workflow approval quorum has not been satisfied");
        } else if (callback.status() == WorkflowTaskStatus.REJECTED) {
            if (summary.rejectionsReceived() == 0)
                throw new SecurityException("Workflow rejection has no persisted human rejection vote");
        } else {
            return Optional.empty();
        }

        Optional<RecordModerationDecisionCommand> proposed = delegate.resolveDecision(callback);
        if (proposed.isEmpty()) return Optional.empty();
        RecordModerationDecisionCommand d = proposed.orElseThrow();
        var provenance = new ModerationWorkflowDecisionProvenance(summary.executionId(),
                summary.approvalsReceived(), summary.rejectionsReceived(),
                summary.approvalsRequired(), summary.approvalSetFingerprint());
        return Optional.of(new RecordModerationDecisionCommand(d.tenantId(), d.moderatorId(), d.feedbackId(),
                d.targetType(), d.targetId(), d.action(), d.reasonCode(), d.expectedResourceVersion(),
                d.idempotencyKey(), d.decidedAt(), d.policyEvaluation(), provenance));
    }
}
