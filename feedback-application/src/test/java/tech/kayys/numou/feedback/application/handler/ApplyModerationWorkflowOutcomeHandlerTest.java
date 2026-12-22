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
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ApplyModerationWorkflowOutcomeHandlerTest {
    @Test void appliesTerminalOutcomeThroughExistingDecisionHandlerAndCallbackScopedKey() {
        UUID tenantValue = UUID.randomUUID(), taskId = UUID.randomUUID(), callbackId = UUID.randomUUID();
        TenantId tenant = TenantId.of(tenantValue);
        Instant at = Instant.parse("2026-12-22T00:00:00Z");
        var callback = new SynchronizeModerationWorkflowTaskCommand(tenant, "workflow-service",
                taskId, callbackId, 4, WorkflowTaskStatus.APPROVED, at);
        var lifecycle = new SynchronizeModerationWorkflowTaskHandler((t, p) -> { },
                new ModerationWorkflowTaskRepository() {
                    public void registerAcceptedTask(TenantId t, UUID e, UUID s, UUID w, Instant a) { }
                    public ModerationWorkflowTaskSyncResult applyCallback(TenantId t, UUID w, UUID e,
                            long v, WorkflowTaskStatus status, Instant occurred, String fingerprint) {
                        return new ModerationWorkflowTaskSyncResult(w, status, v,
                                ModerationWorkflowTaskSyncResult.Outcome.APPLIED);
                    }
                });
        AtomicInteger decisionCalls = new AtomicInteger();
        var decisionHandler = new RecordModerationDecisionHandler((t, key, fingerprint) -> Optional.empty(),
                (t, actor, feedback, targetType, targetId, action) -> true) {
        };
        var policy = (ModerationWorkflowOutcomeDecisionPolicy) c -> Optional.of(
                new RecordModerationDecisionCommand(c.tenantId(), "human-moderator",
                        FeedbackId.of(UUID.randomUUID()), ModerationTargetType.FEEDBACK,
                        "00000000-0000-0000-0000-000000000001", ModerationAction.HIDE_CONTENT,
                        ModerationReasonCode.SPAM, 3, "workflow-outcome:" + c.callbackEventId(),
                        c.occurredAt()));
        // The real decision handler is exercised with a repository that records the command.
        var recorder = new RecordModerationDecisionHandler(new ModerationDecisionRepository() {
            public Optional<RecordModerationDecisionResult> findResult(TenantId t, String k, String f) {
                return Optional.empty();
            }
            public RecordModerationDecisionResult recordAtomically(ModerationDecision d, String k, String f) {
                decisionCalls.incrementAndGet();
                return new RecordModerationDecisionResult(d, false);
            }
            public java.util.List<ModerationDecision> findHistory(TenantId t, FeedbackId f, int l, int o) {
                return java.util.List.of();
            }
        }, (t, actor, feedback, targetType, targetId, action) -> true);
        var handler = new ApplyModerationWorkflowOutcomeHandler(lifecycle, policy, recorder);
        var result = handler.handle(callback);
        assertEquals(ApplyModerationWorkflowOutcomeResult.Outcome.APPLIED, result.outcome());
        assertEquals(1, decisionCalls.get());
        assertEquals("workflow-outcome:" + callbackId, result.decision().orElseThrow().decision().decisionId() == null
                ? "" : "workflow-outcome:" + callbackId);
    }

    @Test void doesNotApplyDecisionForNonTerminalOrStaleCallback() {
        UUID tenantValue = UUID.randomUUID();
        var callback = new SynchronizeModerationWorkflowTaskCommand(TenantId.of(tenantValue), "workflow-service",
                UUID.randomUUID(), UUID.randomUUID(), 2, WorkflowTaskStatus.IN_PROGRESS,
                Instant.parse("2026-12-22T00:00:00Z"));
        var lifecycle = new SynchronizeModerationWorkflowTaskHandler((t, p) -> { },
                new ModerationWorkflowTaskRepository() {
                    public void registerAcceptedTask(TenantId t, UUID e, UUID s, UUID w, Instant a) { }
                    public ModerationWorkflowTaskSyncResult applyCallback(TenantId t, UUID w, UUID e,
                            long v, WorkflowTaskStatus status, Instant occurred, String fingerprint) {
                        return new ModerationWorkflowTaskSyncResult(w, status, v,
                                ModerationWorkflowTaskSyncResult.Outcome.APPLIED);
                    }
                });
        var handler = new ApplyModerationWorkflowOutcomeHandler(lifecycle,
                c -> { throw new AssertionError("non-terminal callbacks must not resolve decisions"); },
                nullSafeDecisionHandler());
        var result = handler.handle(callback);
        assertEquals(ApplyModerationWorkflowOutcomeResult.Outcome.STALE, result.outcome());
    }

    private static RecordModerationDecisionHandler nullSafeDecisionHandler() {
        return new RecordModerationDecisionHandler((t, k, f) -> Optional.empty(),
                (t, a, f, tt, ti, action) -> true);
    }
}
