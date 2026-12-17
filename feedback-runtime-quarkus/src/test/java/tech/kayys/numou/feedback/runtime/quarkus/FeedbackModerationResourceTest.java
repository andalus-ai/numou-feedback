package tech.kayys.numou.feedback.runtime.quarkus;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionHandler;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionResult;
import tech.kayys.numou.feedback.application.port.ModerationAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationDecisionRepository;
import tech.kayys.numou.feedback.application.port.ModerationHistoryAccessPolicy;
import tech.kayys.numou.feedback.application.query.ListModerationHistoryHandler;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FeedbackModerationResourceTest {
    @Test
    void requestCannotChooseTenantOrModeratorAndResponsesAreNoStore() {
        TenantId trustedTenant = TenantId.generate();
        FeedbackId feedbackId = FeedbackId.generate();
        FakeRepository repository = new FakeRepository();
        ModerationAccessPolicy writePolicy = (tenant, actor, parent, type, target, action) ->
                trustedTenant.equals(tenant) && "authenticated-moderator".equals(actor)
                        && feedbackId.equals(parent);
        ModerationHistoryAccessPolicy historyPolicy = (tenant, actor, parent) ->
                trustedTenant.equals(tenant) && "authenticated-moderator".equals(actor)
                        && feedbackId.equals(parent);
        var decisions = new RecordModerationDecisionHandler(repository, writePolicy);
        var history = new ListModerationHistoryHandler(repository, historyPolicy);
        FeedbackModerationRequestContext context = new FeedbackModerationRequestContext() {
            @Override public TenantId tenantId() { return trustedTenant; }
            @Override public String moderatorId() { return "authenticated-moderator"; }
        };
        var resource = new FeedbackModerationResource(decisions, history, context,
                Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));

        var response = resource.record(feedbackId.toString(), "request-key",
                new FeedbackModerationResource.ModerationDecisionRequest(
                        ModerationTargetType.FEEDBACK, feedbackId.toString(),
                        ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM, 0));

        assertEquals(201, response.getStatus());
        assertEquals("no-store, private", response.getHeaderString("Cache-Control"));
        var outcome = (RecordModerationDecisionResult) response.getEntity();
        assertEquals(trustedTenant, outcome.decision().tenantId());
        assertEquals("authenticated-moderator", outcome.decision().moderator().actorId());
        assertEquals(1, repository.decisions.size());

        var historyResponse = resource.list(feedbackId.toString(), 25, 0);
        assertEquals(200, historyResponse.getStatus());
        assertEquals("no-store, private", historyResponse.getHeaderString("Cache-Control"));
    }

    @Test
    void missingTrustedPrincipalIsDeniedBeforeModeration() {
        FakeRepository repository = new FakeRepository();
        var decisions = new RecordModerationDecisionHandler(repository, (t, a, f, type, id, action) -> true);
        var history = new ListModerationHistoryHandler(repository, (t, a, f) -> true);
        FeedbackModerationRequestContext missing = new FeedbackModerationRequestContext() {
            @Override public TenantId tenantId() { return null; }
            @Override public String moderatorId() { return null; }
        };
        var resource = new FeedbackModerationResource(decisions, history, missing,
                Clock.systemUTC());
        FeedbackId id = FeedbackId.generate();
        assertThrows(FeedbackModerationHttpException.class, () -> resource.record(id.toString(), "key",
                new FeedbackModerationResource.ModerationDecisionRequest(
                        ModerationTargetType.FEEDBACK, id.toString(), ModerationAction.HIDE_CONTENT,
                        ModerationReasonCode.SPAM, 0)));
        assertTrue(repository.decisions.isEmpty());
    }

    private static final class FakeRepository implements ModerationDecisionRepository {
        private final List<ModerationDecision> decisions = new ArrayList<>();
        @Override public Optional<RecordModerationDecisionResult> findResult(
                TenantId tenant, String key, String fingerprint) {
            return Optional.empty();
        }
        @Override public RecordModerationDecisionResult recordAtomically(
                ModerationDecision decision, String key, String fingerprint) {
            decisions.add(decision);
            return new RecordModerationDecisionResult(decision, false);
        }
        @Override public List<ModerationDecision> findHistory(
                TenantId tenant, FeedbackId feedback, int limit, int offset) {
            return decisions.stream().filter(d -> d.tenantId().equals(tenant)
                    && d.feedbackId().equals(feedback)).skip(offset).limit(limit).toList();
        }
    }
}
