package tech.kayys.numou.feedback.runtime.quarkus;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.command.*;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalRepository;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Clock;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class FeedbackModerationWorkflowApprovalResourceTest {
    @Test
    void voteUsesOnlyAuthenticatedTenantAndActorAndReturnsNoStore() {
        TenantId tenant = TenantId.generate();
        UUID task = UUID.randomUUID();
        FakeApprovals repository = new FakeApprovals(task);
        var handler = new RecordModerationWorkflowApprovalHandler(
                (t, actor, id) -> tenant.equals(t) && actor.equals(new FeedbackActor("user", "human-7"))
                        && task.equals(id), repository);
        var resource = resource(tenant, "human-7", repository, handler, (t, a, id) -> true);

        var response = resource.vote(task.toString(), "vote-1",
                new FeedbackModerationWorkflowApprovalResource.ApprovalVoteRequest(ModerationWorkflowApprovalVote.APPROVE));

        assertEquals(201, response.getStatus());
        assertEquals("no-store, private", response.getHeaderString("Cache-Control"));
        assertEquals(tenant, repository.lastTenant);
        assertEquals("human-7", repository.lastActor.actorId());
        assertEquals(ModerationWorkflowApprovalVote.APPROVE, repository.lastVote);
    }

    @Test
    void historyAuthorizationIsCheckedBeforeAnyApprovalRepositoryRead() {
        TenantId tenant = TenantId.generate();
        UUID task = UUID.randomUUID();
        FakeApprovals repository = new FakeApprovals(task);
        var handler = new RecordModerationWorkflowApprovalHandler((t, a, id) -> true, repository);
        var resource = resource(tenant, "reader-1", repository, handler, (t, a, id) -> false);

        assertThrows(FeedbackModerationHttpException.class, () -> resource.history(task.toString(), 25, 0));
        assertEquals(0, repository.summaryReads);
        assertEquals(0, repository.historyReads);
    }

    @Test
    void absentAuthenticatedTenantCannotCastVote() {
        FakeApprovals repository = new FakeApprovals(UUID.randomUUID());
        var handler = new RecordModerationWorkflowApprovalHandler((t, a, id) -> true, repository);
        var context = new FeedbackModerationRequestContext() {
            @Override public TenantId tenantId() { return null; }
            @Override public String moderatorId() { return "human-1"; }
        };
        var resource = new FeedbackModerationWorkflowApprovalResource(handler, repository, context,
                (t, a, id) -> true, Clock.systemUTC());
        assertThrows(FeedbackModerationHttpException.class, () -> resource.vote(
                UUID.randomUUID().toString(), "k",
                new FeedbackModerationWorkflowApprovalResource.ApprovalVoteRequest(ModerationWorkflowApprovalVote.REJECT)));
        assertNull(repository.lastTenant);
    }

    @Test
    void servicePrincipalCannotCastHumanApprovalVote() {
        TenantId tenant = TenantId.generate();
        FakeApprovals repository = new FakeApprovals(UUID.randomUUID());
        var handler = new RecordModerationWorkflowApprovalHandler((t, a, id) -> true, repository);
        FeedbackModerationRequestContext serviceContext = new FeedbackModerationRequestContext() {
            @Override public TenantId tenantId() { return tenant; }
            @Override public String moderatorId() { return "workflow-service"; }
            @Override public String moderatorActorType() { return "service"; }
        };
        var resource = new FeedbackModerationWorkflowApprovalResource(handler, repository,
                serviceContext, (t, a, id) -> true, Clock.systemUTC());

        assertThrows(FeedbackModerationHttpException.class, () -> resource.vote(
                UUID.randomUUID().toString(), "service-vote",
                new FeedbackModerationWorkflowApprovalResource.ApprovalVoteRequest(ModerationWorkflowApprovalVote.APPROVE)));
        assertNull(repository.lastTenant);
    }

    private static FeedbackModerationWorkflowApprovalResource resource(
            TenantId tenant, String actor, FakeApprovals repository,
            RecordModerationWorkflowApprovalHandler handler,
            ModerationWorkflowApprovalHistoryAccessPolicy history) {
        FeedbackModerationRequestContext context = new FeedbackModerationRequestContext() {
            @Override public TenantId tenantId() { return tenant; }
            @Override public String moderatorId() { return actor; }
            @Override public String moderatorActorType() { return "user"; }
        };
        return new FeedbackModerationWorkflowApprovalResource(handler, repository, context, history,
                Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), java.time.ZoneOffset.UTC));
    }

    private static final class FakeApprovals implements ModerationWorkflowApprovalRepository {
        final UUID task;
        TenantId lastTenant;
        FeedbackActor lastActor;
        ModerationWorkflowApprovalVote lastVote;
        int summaryReads;
        int historyReads;
        FakeApprovals(UUID task) { this.task = task; }
        @Override public RecordModerationWorkflowApprovalResult recordAtomically(
                TenantId tenant, UUID taskId, FeedbackActor actor, ModerationWorkflowApprovalVote vote,
                Instant at, String key, String fingerprint) {
            lastTenant = tenant; lastActor = actor; lastVote = vote;
            var approval = new ModerationWorkflowApproval(UUID.randomUUID(), tenant, UUID.randomUUID(),
                    taskId, actor, vote, at);
            return new RecordModerationWorkflowApprovalResult(approval,
                    new ModerationWorkflowApprovalSummary(approval.executionId(), "initiator", 2,
                            vote == ModerationWorkflowApprovalVote.APPROVE ? 1 : 0,
                            vote == ModerationWorkflowApprovalVote.REJECT ? 1 : 0, "a".repeat(64)), false);
        }
        @Override public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId tenant, UUID taskId) {
            summaryReads++;
            return Optional.of(new ModerationWorkflowApprovalSummary(UUID.randomUUID(), "initiator",
                    2, 1, 0, "a".repeat(64)));
        }
        @Override public List<ModerationWorkflowApproval> findHistory(TenantId tenant, UUID taskId, int limit, int offset) {
            historyReads++;
            return List.of();
        }
    }
}
