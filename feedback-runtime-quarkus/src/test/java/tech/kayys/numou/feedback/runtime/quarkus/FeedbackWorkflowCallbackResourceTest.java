package tech.kayys.numou.feedback.runtime.quarkus;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.command.*;
import tech.kayys.numou.feedback.application.handler.*;
import tech.kayys.numou.feedback.application.port.*;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Clock;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class FeedbackWorkflowCallbackResourceTest {
    @Test
    void unverifiedCallbackIsRejectedBeforeLifecycleAuthorizationOrLookup() {
        TenantId tenant = TenantId.generate();
        FakeTasks tasks = new FakeTasks();
        var fixture = fixture(tenant, tasks, (t, p) -> fail("unverified callback must not reach authorization"));
        var context = context(tenant, "workflow-service", false);
        var resource = new FeedbackWorkflowCallbackResource(fixture, context,
                Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), java.time.ZoneOffset.UTC));

        assertThrows(FeedbackModerationHttpException.class, () -> resource.receive(validRequest()));
        assertNull(tasks.lastTenant);
    }

    @Test
    void verifiedCallbackUsesTrustedTenantAndPrincipalAndReturnsNoStore() {
        TenantId tenant = TenantId.generate();
        FakeTasks tasks = new FakeTasks();
        String[] principal = new String[1];
        var fixture = fixture(tenant, tasks, (t, p) -> {
            assertEquals(tenant, t);
            principal[0] = p;
        });
        var resource = new FeedbackWorkflowCallbackResource(fixture,
                context(tenant, "numou-workflow", true),
                Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), java.time.ZoneOffset.UTC));

        var response = resource.receive(validRequest());

        assertEquals(200, response.getStatus());
        assertEquals("no-store, private", response.getHeaderString("Cache-Control"));
        assertEquals(tenant, tasks.lastTenant);
        assertEquals("numou-workflow", principal[0]);
        assertEquals(WorkflowTaskStatus.APPROVED, tasks.lastStatus);
    }

    private static FeedbackWorkflowCallbackResource.WorkflowCallbackRequest validRequest() {
        return new FeedbackWorkflowCallbackResource.WorkflowCallbackRequest(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), 4,
                WorkflowTaskStatus.APPROVED, Instant.parse("2026-12-28T00:00:00Z"));
    }

    private static WorkflowCallbackRequestContext context(TenantId tenant, String principal, boolean verified) {
        return new WorkflowCallbackRequestContext() {
            @Override public TenantId tenantId() { return tenant; }
            @Override public String workflowPrincipal() { return principal; }
            @Override public boolean callbackVerified() { return verified; }
        };
    }

    private static ApplyModerationWorkflowOutcomeHandler fixture(TenantId tenant, FakeTasks tasks,
            ModerationWorkflowCallbackAccessPolicy callbackAccess) {
        var lifecycle = new SynchronizeModerationWorkflowTaskHandler(callbackAccess, tasks);
        var decisions = new RecordModerationDecisionHandler(new FakeDecisions(),
                (t, moderator, feedback, targetType, targetId, action) -> true);
        return new ApplyModerationWorkflowOutcomeHandler(lifecycle, callback -> Optional.empty(),
                new FakeApprovals(), decisions);
    }

    private static final class FakeTasks implements ModerationWorkflowTaskRepository {
        TenantId lastTenant;
        WorkflowTaskStatus lastStatus;
        @Override public void registerAcceptedTask(TenantId tenant, UUID execution, UUID source,
                UUID task, Instant acceptedAt) { }
        @Override public ModerationWorkflowTaskSyncResult applyCallback(TenantId tenant, UUID task,
                UUID event, long version, WorkflowTaskStatus status, Instant occurredAt, String fingerprint) {
            lastTenant = tenant;
            lastStatus = status;
            return new ModerationWorkflowTaskSyncResult(task, status, version,
                    ModerationWorkflowTaskSyncResult.Outcome.APPLIED);
        }
    }

    private static final class FakeApprovals implements ModerationWorkflowApprovalRepository {
        @Override public RecordModerationWorkflowApprovalResult recordAtomically(TenantId tenant, UUID task,
                FeedbackActor actor, ModerationWorkflowApprovalVote vote, Instant at, String key, String fingerprint) {
            throw new UnsupportedOperationException();
        }
        @Override public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId tenant, UUID task) {
            return Optional.empty();
        }
        @Override public List<ModerationWorkflowApproval> findHistory(TenantId tenant, UUID task, int limit, int offset) {
            return List.of();
        }
    }

    private static final class FakeDecisions implements ModerationDecisionRepository {
        @Override public Optional<RecordModerationDecisionResult> findResult(TenantId tenant, String key, String fingerprint) {
            return Optional.empty();
        }
        @Override public RecordModerationDecisionResult recordAtomically(ModerationDecision decision, String key, String fingerprint) {
            throw new UnsupportedOperationException();
        }
        @Override public List<ModerationDecision> findHistory(TenantId tenant, FeedbackId feedback, int limit, int offset) {
            return List.of();
        }
    }
}
