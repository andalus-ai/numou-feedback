package tech.kayys.numou.feedback.application.command;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.*;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class RecordModerationWorkflowApprovalHandlerTest {
    @Test void authorizesBeforeRepositoryAccessAndRecordsDistinctVote() {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        UUID task = UUID.randomUUID(), execution = UUID.randomUUID();
        FeedbackActor actor = new FeedbackActor("staff", "reviewer-1");
        AtomicBoolean called = new AtomicBoolean();
        ModerationWorkflowApprovalRepository repository = new ModerationWorkflowApprovalRepository() {
            public RecordModerationWorkflowApprovalResult recordAtomically(TenantId t, UUID w,
                    FeedbackActor a, ModerationWorkflowApprovalVote vote, Instant at, String key, String fp) {
                called.set(true);
                var approval = new ModerationWorkflowApproval(UUID.randomUUID(), t, execution, w, a, vote, at);
                var summary = new ModerationWorkflowApprovalSummary(execution, "submitter", 2, 1, 0,
                        "a".repeat(64));
                return new RecordModerationWorkflowApprovalResult(approval, summary, false);
            }
            public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId t, UUID w) {
                return Optional.empty();
            }
            public java.util.List<ModerationWorkflowApproval> findHistory(TenantId t, UUID w, int l, int o) {
                return java.util.List.of();
            }
        };
        var handler = new RecordModerationWorkflowApprovalHandler((t, a, w) -> true, repository);
        var result = handler.handle(new RecordModerationWorkflowApprovalCommand(tenant, task, actor,
                ModerationWorkflowApprovalVote.APPROVE, "approval-1", Instant.parse("2026-12-25T00:00:00Z")));
        assertTrue(called.get());
        assertEquals(1, result.summary().approvalsReceived());
        assertEquals(2, result.summary().approvalsRequired());
        assertFalse(result.replayed());
    }

    @Test void deniedApproverCannotProbeTaskOrApprovalLedger() {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        AtomicBoolean called = new AtomicBoolean();
        ModerationWorkflowApprovalRepository repository = new ModerationWorkflowApprovalRepository() {
            public RecordModerationWorkflowApprovalResult recordAtomically(TenantId t, UUID w,
                    FeedbackActor a, ModerationWorkflowApprovalVote vote, Instant at, String key, String fp) {
                called.set(true); throw new AssertionError("repository must not be reached");
            }
            public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId t, UUID w) {
                called.set(true); throw new AssertionError("repository must not be reached");
            }
            public java.util.List<ModerationWorkflowApproval> findHistory(TenantId t, UUID w, int l, int o) {
                called.set(true); throw new AssertionError("repository must not be reached");
            }
        };
        var handler = new RecordModerationWorkflowApprovalHandler((t, a, w) -> false, repository);
        assertThrows(SecurityException.class, () -> handler.handle(new RecordModerationWorkflowApprovalCommand(
                tenant, UUID.randomUUID(), new FeedbackActor("staff", "unauthorized"),
                ModerationWorkflowApprovalVote.APPROVE, "approval-denied",
                Instant.parse("2026-12-25T00:00:00Z"))));
        assertFalse(called.get());
    }

    @Test void quorumDecoratorRequiresDistinctPersistedApprovalThresholdAndAttachesProvenance() {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        UUID task = UUID.randomUUID(), execution = UUID.randomUUID();
        var summary = new ModerationWorkflowApprovalSummary(execution, "submitter", 2, 2, 0,
                "b".repeat(64));
        ModerationWorkflowApprovalRepository repository = new ModerationWorkflowApprovalRepository() {
            public RecordModerationWorkflowApprovalResult recordAtomically(TenantId t, UUID w,
                    FeedbackActor a, ModerationWorkflowApprovalVote vote, Instant at, String key, String fp) {
                throw new UnsupportedOperationException();
            }
            public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId t, UUID w) {
                assertEquals(tenant, t); assertEquals(task, w); return Optional.of(summary);
            }
            public java.util.List<ModerationWorkflowApproval> findHistory(TenantId t, UUID w, int l, int o) {
                return java.util.List.of();
            }
        };
        FeedbackId feedback = FeedbackId.of(UUID.randomUUID());
        ModerationWorkflowOutcomeDecisionPolicy delegate = callback -> Optional.of(
                new RecordModerationDecisionCommand(tenant, "moderator", feedback,
                        ModerationTargetType.FEEDBACK, feedback.toString(), ModerationAction.HIDE_CONTENT,
                        ModerationReasonCode.SPAM, 3, "workflow-outcome:" + callback.callbackEventId(),
                        callback.occurredAt()));
        var policy = new QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy(delegate, repository);
        var callback = new SynchronizeModerationWorkflowTaskCommand(tenant, "workflow", task,
                UUID.randomUUID(), 5, WorkflowTaskStatus.APPROVED, Instant.parse("2026-12-25T00:00:00Z"));
        var decision = policy.resolveDecision(callback).orElseThrow();
        assertEquals(execution, decision.workflowProvenance().executionId());
        assertEquals(2, decision.workflowProvenance().approvalsReceived());
        assertEquals("b".repeat(64), decision.workflowProvenance().approvalSetFingerprint());
    }

    @Test void approvedWorkflowOutcomeFailsClosedBelowQuorum() {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        UUID task = UUID.randomUUID();
        var repository = new ModerationWorkflowApprovalRepository() {
            public RecordModerationWorkflowApprovalResult recordAtomically(TenantId t, UUID w,
                    FeedbackActor a, ModerationWorkflowApprovalVote vote, Instant at, String key, String fp) {
                throw new UnsupportedOperationException();
            }
            public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId t, UUID w) {
                return Optional.of(new ModerationWorkflowApprovalSummary(UUID.randomUUID(), "submitter",
                        3, 2, 0, "c".repeat(64)));
            }
            public java.util.List<ModerationWorkflowApproval> findHistory(TenantId t, UUID w, int l, int o) {
                return java.util.List.of();
            }
        };
        var policy = new QuorumEnforcingModerationWorkflowOutcomeDecisionPolicy(c -> {
            throw new AssertionError("decision mapping must not run below quorum");
        }, repository);
        var callback = new SynchronizeModerationWorkflowTaskCommand(tenant, "workflow", task,
                UUID.randomUUID(), 5, WorkflowTaskStatus.APPROVED, Instant.parse("2026-12-25T00:00:00Z"));
        assertThrows(SecurityException.class, () -> policy.resolveDecision(callback));
    }
}
