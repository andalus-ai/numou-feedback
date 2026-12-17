package tech.kayys.numou.feedback.application.command;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.ModerationAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationDecisionRepository;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RecordModerationDecisionHandlerTest {
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @Test
    void persistsAuthorizedDecisionAndReturnsReplay() {
        TenantId tenant = TenantId.generate();
        FeedbackId feedbackId = FeedbackId.generate();
        FakeRepository repository = new FakeRepository();
        ModerationAccessPolicy policy = (t, moderator, parent, type, target, action) ->
                tenant.equals(t) && "moderator-1".equals(moderator)
                        && feedbackId.equals(parent) && type == ModerationTargetType.FEEDBACK;
        RecordModerationDecisionHandler handler = new RecordModerationDecisionHandler(repository, policy);
        RecordModerationDecisionCommand command = command(tenant, feedbackId, "moderator-1");

        RecordModerationDecisionResult first = handler.handle(command);
        RecordModerationDecisionCommand retriedAtLaterTime = new RecordModerationDecisionCommand(
                command.tenantId(), command.moderatorId(), command.feedbackId(), command.targetType(),
                command.targetId(), command.action(), command.reasonCode(),
                command.expectedResourceVersion(), command.idempotencyKey(), NOW.plusSeconds(30));
        RecordModerationDecisionResult retry = handler.handle(retriedAtLaterTime);

        assertEquals(ModerationAction.HIDE_CONTENT, first.decision().action());
        assertEquals(tenant, first.decision().tenantId());
        assertFalse(first.replayed());
        assertTrue(retry.replayed());
        assertEquals(first.decision().decisionId(), retry.decision().decisionId());
        assertEquals(1, repository.writeCount.get());
    }

    @Test
    void rejectsUnauthorizedModeratorBeforeRepositoryAccess() {
        TenantId tenant = TenantId.generate();
        FakeRepository repository = new FakeRepository();
        RecordModerationDecisionHandler handler = new RecordModerationDecisionHandler(
                repository, (t, moderator, parent, type, target, action) -> false);

        assertThrows(SecurityException.class,
                () -> handler.handle(command(tenant, FeedbackId.generate(), "untrusted")));
        assertEquals(0, repository.lookupCount.get());
        assertEquals(0, repository.writeCount.get());
    }

    @Test
    void validatesRequiredIdempotencyAndTargetFields() {
        TenantId tenant = TenantId.generate();
        FakeRepository repository = new FakeRepository();
        RecordModerationDecisionHandler handler = new RecordModerationDecisionHandler(
                repository, (t, moderator, parent, type, target, action) -> true);
        RecordModerationDecisionCommand invalid = new RecordModerationDecisionCommand(
                tenant, "moderator-1", FeedbackId.generate(), ModerationTargetType.COMMENT,
                "comment-1", ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM,
                0, " ", NOW);

        assertThrows(IllegalArgumentException.class, () -> handler.handle(invalid));
        assertEquals(0, repository.writeCount.get());
    }

    private static RecordModerationDecisionCommand command(
            TenantId tenant, FeedbackId feedbackId, String moderatorId) {
        return new RecordModerationDecisionCommand(tenant, moderatorId, feedbackId,
                ModerationTargetType.FEEDBACK, feedbackId.toString(),
                ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM,
                3, "moderation-key-1", NOW);
    }

    private static final class FakeRepository implements ModerationDecisionRepository {
        private final AtomicInteger lookupCount = new AtomicInteger();
        private final AtomicInteger writeCount = new AtomicInteger();
        private TenantId tenantId;
        private String key;
        private String fingerprint;
        private RecordModerationDecisionResult result;

        @Override
        public Optional<RecordModerationDecisionResult> findResult(
                TenantId tenantId, String idempotencyKey, String requestFingerprint) {
            lookupCount.incrementAndGet();
            if (result == null || !tenantId.equals(this.tenantId) || !idempotencyKey.equals(key)) {
                return Optional.empty();
            }
            if (!fingerprint.equals(requestFingerprint)) {
                throw new IllegalStateException("Idempotency key reused for a different request");
            }
            return Optional.of(result);
        }

        @Override
        public java.util.List<ModerationDecision> findHistory(
                TenantId tenantId, FeedbackId feedbackId, int limit, int offset) {
            return java.util.List.of();
        }

        @Override
        public RecordModerationDecisionResult recordAtomically(
                ModerationDecision decision, String idempotencyKey, String requestFingerprint) {
            writeCount.incrementAndGet();
            this.tenantId = decision.tenantId();
            this.key = idempotencyKey;
            this.fingerprint = requestFingerprint;
            this.result = new RecordModerationDecisionResult(decision, false);
            return result;
        }
    }
}
