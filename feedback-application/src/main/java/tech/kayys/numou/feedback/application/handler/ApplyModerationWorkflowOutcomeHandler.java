package tech.kayys.numou.feedback.application.handler;

import tech.kayys.numou.feedback.application.command.ApplyModerationWorkflowOutcomeResult;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionCommand;
import tech.kayys.numou.feedback.application.command.SynchronizeModerationWorkflowTaskCommand;
import tech.kayys.numou.feedback.application.command.ModerationWorkflowTaskSyncResult;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowOutcomeDecisionPolicy;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalRepository;
import tech.kayys.numou.feedback.application.port.QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy;
import java.util.Objects;
import java.util.Optional;

/**
 * Orchestrates terminal Workflow outcomes through the existing authorized moderation decision use
 * case. Lifecycle synchronization commits first; if the process fails afterwards, replaying the
 * same callback safely retries the decision using the callback-scoped idempotency key.
 */
public final class ApplyModerationWorkflowOutcomeHandler {
    private static final String IDEMPOTENCY_PREFIX = "workflow-outcome:";
    private final SynchronizeModerationWorkflowTaskHandler lifecycle;
    private final ModerationWorkflowOutcomeDecisionPolicy outcomePolicy;
    private final RecordModerationDecisionHandler decisions;

    public ApplyModerationWorkflowOutcomeHandler(
            SynchronizeModerationWorkflowTaskHandler lifecycle,
            ModerationWorkflowOutcomeDecisionPolicy outcomePolicy,
            ModerationWorkflowApprovalRepository approvals,
            RecordModerationDecisionHandler decisions) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle cannot be null");
        this.outcomePolicy = new QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy(
                Objects.requireNonNull(outcomePolicy, "outcomePolicy cannot be null"),
                Objects.requireNonNull(approvals, "approvals cannot be null"));
        this.decisions = Objects.requireNonNull(decisions, "decisions cannot be null");
    }

    public ApplyModerationWorkflowOutcomeResult handle(SynchronizeModerationWorkflowTaskCommand callback) {
        Objects.requireNonNull(callback, "callback cannot be null");
        var synchronizedTask = lifecycle.handle(callback);
        if (synchronizedTask.outcome() == ModerationWorkflowTaskSyncResult.Outcome.STALE) {
            return new ApplyModerationWorkflowOutcomeResult(synchronizedTask, Optional.empty(),
                    ApplyModerationWorkflowOutcomeResult.Outcome.STALE);
        }
        if (synchronizedTask.status() != tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus.APPROVED
                && synchronizedTask.status() != tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus.REJECTED) {
            return new ApplyModerationWorkflowOutcomeResult(synchronizedTask, Optional.empty(),
                    ApplyModerationWorkflowOutcomeResult.Outcome.LIFECYCLE_ONLY);
        }

        // Resolve again for REPLAYED callbacks: this repairs a crash after lifecycle commit but
        // before the moderation decision transaction. Decision idempotency prevents double apply.
        Optional<RecordModerationDecisionCommand> proposed = outcomePolicy.resolveDecision(callback);
        if (proposed.isEmpty()) {
            return new ApplyModerationWorkflowOutcomeResult(synchronizedTask, Optional.empty(),
                    ApplyModerationWorkflowOutcomeResult.Outcome.NO_DECISION);
        }
        RecordModerationDecisionCommand decision = proposed.orElseThrow();
        String expectedKey = IDEMPOTENCY_PREFIX + callback.callbackEventId();
        if (!callback.tenantId().equals(decision.tenantId())) {
            throw new SecurityException("Workflow outcome decision tenant does not match authenticated callback");
        }
        if (!expectedKey.equals(decision.idempotencyKey())) {
            throw new IllegalArgumentException("Workflow outcome decision must use the callback-scoped idempotency key");
        }
        if (!callback.occurredAt().equals(decision.decidedAt())) {
            throw new IllegalArgumentException("Workflow outcome decision time must match the verified callback time");
        }

        var recorded = decisions.handle(decision);
        return new ApplyModerationWorkflowOutcomeResult(synchronizedTask, Optional.of(recorded),
                recorded.replayed() ? ApplyModerationWorkflowOutcomeResult.Outcome.REPLAYED
                        : ApplyModerationWorkflowOutcomeResult.Outcome.APPLIED);
    }
}
