package tech.kayys.numou.feedback.application.handler;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.command.*;
import tech.kayys.numou.feedback.application.port.*;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ApplyModerationWorkflowOutcomeHandlerTest {
    @Test void appliesTerminalOutcomeThroughExistingDecisionHandlerAndCallbackScopedKey() {
        UUID tenantValue = UUID.randomUUID(), taskId = UUID.randomUUID(), callbackId = UUID.randomUUID();
        FeedbackId feedbackId = FeedbackId.of(UUID.randomUUID());
        TenantId tenant = TenantId.of(tenantValue);
        Instant at = Instant.parse("2026-12-22T00:00:00Z");
        var callback = new SynchronizeModerationWorkflowTaskCommand(tenant, "workflow-service",
                taskId, callbackId, 4, WorkflowTaskStatus.APPROVED, at);
        AtomicReference<String> persistedKey = new AtomicReference<>();
        var decisionRepository = new ModerationDecisionRepository() {
            public Optional<RecordModerationDecisionResult> findResult(TenantId t, String k, String f) {
                return Optional.empty();
            }
            public RecordModerationDecisionResult recordAtomically(ModerationDecision d, String k, String f) {
                persistedKey.set(k);
                return new RecordModerationDecisionResult(d, false);
            }
            public java.util.List<ModerationDecision> findHistory(TenantId t, FeedbackId f, int l, int o) {
                return java.util.List.of();
            }
        };
        var decisionHandler = new RecordModerationDecisionHandler(decisionRepository,
                (t, actor, feedback, targetType, targetId, action) -> true);
        var policy = (ModerationWorkflowOutcomeDecisionPolicy) c -> Optional.of(
                new RecordModerationDecisionCommand(c.tenantId(), "human-moderator",
                        feedbackId, ModerationTargetType.FEEDBACK, feedbackId.toString(),
                        ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM, 3,
                        "workflow-outcome:" + c.callbackEventId(), c.occurredAt()));
        var handler = new ApplyModerationWorkflowOutcomeHandler(lifecycle(
                WorkflowTaskStatus.APPROVED, ModerationWorkflowTaskSyncResult.Outcome.APPLIED),
                policy, approvals(2, 2, 0), decisionHandler);
        var result = handler.handle(callback);
        assertEquals(ApplyModerationWorkflowOutcomeResult.Outcome.APPLIED, result.outcome());
        assertEquals("workflow-outcome:" + callbackId, persistedKey.get());
        assertTrue(result.decision().isPresent());
        assertEquals(2, result.decision().orElseThrow().decision().workflowProvenance().approvalsReceived());
        assertEquals(0, result.decision().orElseThrow().decision().workflowProvenance().rejectionsReceived());
    }

    @Test void nonTerminalCallbackDoesNotResolveOrApplyDecision() {
        var callback = new SynchronizeModerationWorkflowTaskCommand(TenantId.of(UUID.randomUUID()),
                "workflow-service", UUID.randomUUID(), UUID.randomUUID(), 2,
                WorkflowTaskStatus.IN_PROGRESS, Instant.parse("2026-12-22T00:00:00Z"));
        var handler = new ApplyModerationWorkflowOutcomeHandler(lifecycle(
                WorkflowTaskStatus.IN_PROGRESS, ModerationWorkflowTaskSyncResult.Outcome.APPLIED),
                c -> { throw new AssertionError("non-terminal callbacks must not resolve decisions"); },
                approvals(2, 0, 0), new RecordModerationDecisionHandler((t, k, f) -> Optional.empty(),
                        (t, a, f, tt, ti, action) -> true));
        assertEquals(ApplyModerationWorkflowOutcomeResult.Outcome.LIFECYCLE_ONLY,
                handler.handle(callback).outcome());
    }

    @Test void replayedTerminalCallbackRetriesDecisionResolutionAfterLifecycleCommit() {
        var callback = new SynchronizeModerationWorkflowTaskCommand(TenantId.of(UUID.randomUUID()),
                "workflow-service", UUID.randomUUID(), UUID.randomUUID(), 4,
                WorkflowTaskStatus.REJECTED, Instant.parse("2026-12-22T00:00:00Z"));
        java.util.concurrent.atomic.AtomicInteger resolutions = new java.util.concurrent.atomic.AtomicInteger();
        var handler = new ApplyModerationWorkflowOutcomeHandler(lifecycle(
                WorkflowTaskStatus.REJECTED, ModerationWorkflowTaskSyncResult.Outcome.REPLAYED),
                c -> { resolutions.incrementAndGet(); return Optional.empty(); },
                approvals(2, 0, 1), new RecordModerationDecisionHandler((t, k, f) -> Optional.empty(),
                        (t, a, f, tt, ti, action) -> true));
        assertEquals(ApplyModerationWorkflowOutcomeResult.Outcome.NO_DECISION,
                handler.handle(callback).outcome());
        assertEquals(1, resolutions.get());
    }

    @Test void rejectedWorkflowOutcomeRequiresPersistedHumanRejectionVote() {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        UUID task = UUID.randomUUID();
        var policy = new QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy(c -> {
            throw new AssertionError("decision mapping must not run without a rejection vote");
        }, approvals(2, 1, 0));
        var callback = new SynchronizeModerationWorkflowTaskCommand(tenant, "workflow-service", task,
                UUID.randomUUID(), 5, WorkflowTaskStatus.REJECTED, Instant.parse("2026-12-22T00:00:00Z"));
        assertThrows(SecurityException.class, () -> policy.resolveDecision(callback));
    }

    @Test void staleCallbackDoesNotResolveOrApplyDecision() {
        var callback = new SynchronizeModerationWorkflowTaskCommand(TenantId.of(UUID.randomUUID()),
                "workflow-service", UUID.randomUUID(), UUID.randomUUID(), 2,
                WorkflowTaskStatus.APPROVED, Instant.parse("2026-12-22T00:00:00Z"));
        var handler = new ApplyModerationWorkflowOutcomeHandler(lifecycle(
                WorkflowTaskStatus.APPROVED, ModerationWorkflowTaskSyncResult.Outcome.STALE),
                c -> { throw new AssertionError("stale callbacks must not resolve decisions"); },
                approvals(2, 0, 0), new RecordModerationDecisionHandler((t, k, f) -> Optional.empty(),
                        (t, a, f, tt, ti, action) -> true));
        assertEquals(ApplyModerationWorkflowOutcomeResult.Outcome.STALE,
                handler.handle(callback).outcome());
    }

    private static ModerationWorkflowApprovalRepository approvals(int required, int approved, int rejected) {
        return new ModerationWorkflowApprovalRepository() {
            public RecordModerationWorkflowApprovalResult recordAtomically(
                    TenantId t, UUID w, tech.kayys.numou.feedback.domain.FeedbackActor a,
                    ModerationWorkflowApprovalVote vote, Instant at, String key, String fingerprint) {
                throw new UnsupportedOperationException();
            }
            public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId t, UUID w) {
                return Optional.of(new ModerationWorkflowApprovalSummary(UUID.randomUUID(), "submitter",
                        required, approved, rejected, "d".repeat(64)));
            }
            public java.util.List<ModerationWorkflowApproval> findHistory(TenantId t, UUID w, int l, int o) {
                return java.util.List.of();
            }
        };
    }

    private static SynchronizeModerationWorkflowTaskHandler lifecycle(
            WorkflowTaskStatus status, ModerationWorkflowTaskSyncResult.Outcome outcome) {
        return new SynchronizeModerationWorkflowTaskHandler((t, p) -> { },
                new ModerationWorkflowTaskRepository() {
                    public void registerAcceptedTask(TenantId t, UUID e, UUID s, UUID w, Instant a) { }
                    public ModerationWorkflowTaskSyncResult applyCallback(TenantId t, UUID w, UUID e,
                            long v, WorkflowTaskStatus callbackStatus, Instant occurred, String fingerprint) {
                        return new ModerationWorkflowTaskSyncResult(w, status, v, outcome);
                    }
                });
    }
}
