package tech.kayys.numou.feedback.application.command;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.FeedbackLifecycleAccessPolicy;
import tech.kayys.numou.feedback.application.port.FeedbackRepository;
import tech.kayys.numou.feedback.domain.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ChangeFeedbackLifecycleHandlerTest {
    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");

    @Test
    void persistsAuthorizedTransitionAndReturnsIdempotentReplay() {
        TenantId tenant = TenantId.generate();
        Feedback aggregate = Feedback.submit(FeedbackId.generate(), tenant,
                new FeedbackActor("user", "author-1"), FeedbackKind.BUG,
                FeedbackPriority.NORMAL, "Checkout", "Checkout failed",
                FeedbackContext.empty(), NOW);
        FakeRepository repository = new FakeRepository(aggregate);
        FeedbackLifecycleAccessPolicy policy = (t, actor, id, action) ->
                tenant.equals(t) && "moderator-1".equals(actor) && aggregate.id().equals(id);
        ChangeFeedbackLifecycleHandler handler = new ChangeFeedbackLifecycleHandler(repository, policy);
        ChangeFeedbackLifecycleCommand command = command(tenant, aggregate.id(), "moderator-1");

        FeedbackLifecycleResult first = handler.handle(command);
        FeedbackLifecycleResult retry = handler.handle(command);

        assertEquals(FeedbackStatus.TRIAGED, repository.aggregate.status());
        assertEquals(1, first.version());
        assertFalse(first.replayed());
        assertTrue(retry.replayed());
        assertEquals(first.version(), retry.version());
        assertEquals(1, repository.updateCount.get());
    }

    @Test
    void rejectsUnauthorizedActorBeforeReadingOrWritingAggregate() {
        TenantId tenant = TenantId.generate();
        Feedback aggregate = Feedback.submit(FeedbackId.generate(), tenant,
                new FeedbackActor("user", "author-1"), FeedbackKind.BUG,
                FeedbackPriority.NORMAL, "Checkout", "Checkout failed",
                FeedbackContext.empty(), NOW);
        FakeRepository repository = new FakeRepository(aggregate);
        ChangeFeedbackLifecycleHandler handler = new ChangeFeedbackLifecycleHandler(
                repository, (t, actor, id, action) -> false);

        assertThrows(SecurityException.class,
                () -> handler.handle(command(tenant, aggregate.id(), "intruder")));
        assertEquals(0, repository.updateCount.get());
    }

    @Test
    void invalidDomainTransitionDoesNotPersist() {
        TenantId tenant = TenantId.generate();
        Feedback aggregate = Feedback.submit(FeedbackId.generate(), tenant,
                new FeedbackActor("user", "author-1"), FeedbackKind.BUG,
                FeedbackPriority.NORMAL, "Checkout", "Checkout failed",
                FeedbackContext.empty(), NOW);
        FakeRepository repository = new FakeRepository(aggregate);
        ChangeFeedbackLifecycleHandler handler = new ChangeFeedbackLifecycleHandler(
                repository, (t, actor, id, action) -> true);

        handler.handle(command(tenant, aggregate.id(), "moderator-1"));
        ChangeFeedbackLifecycleCommand invalid = new ChangeFeedbackLifecycleCommand(
                tenant, "moderator-1", aggregate.id(), FeedbackLifecycleAction.RESOLVE,
                null, "resolve-key", NOW.plusSeconds(1));
        assertThrows(RuntimeException.class, () -> handler.handle(invalid));
        assertEquals(1, repository.updateCount.get());
    }

    private static ChangeFeedbackLifecycleCommand command(TenantId tenant, FeedbackId id, String actor) {
        return new ChangeFeedbackLifecycleCommand(tenant, actor, id,
                FeedbackLifecycleAction.TRIAGE, null, "triage-key", NOW);
    }

    private static final class FakeRepository implements FeedbackRepository {
        private Feedback aggregate;
        private String key;
        private String hash;
        private FeedbackLifecycleResult result;
        private final AtomicInteger updateCount = new AtomicInteger();

        private FakeRepository(Feedback aggregate) { this.aggregate = aggregate; }

        @Override public FeedbackId save(Feedback feedback, String idempotencyKey) {
            aggregate = feedback;
            return feedback.id();
        }

        @Override public Optional<Feedback> findById(TenantId tenantId, FeedbackId id) {
            return aggregate.tenantId().equals(tenantId) && aggregate.id().equals(id)
                    ? Optional.of(aggregate) : Optional.empty();
        }

        @Override public Optional<FeedbackLifecycleResult> findLifecycleResult(
                TenantId tenantId, String idempotencyKey, String requestHash) {
            if (result == null || !tenantId.equals(aggregate.tenantId()) || !idempotencyKey.equals(key)) {
                return Optional.empty();
            }
            if (!requestHash.equals(hash)) throw new IllegalStateException("key reused for another request");
            return Optional.of(result);
        }

        @Override public FeedbackLifecycleResult updateLifecycle(
                Feedback feedback, int expectedVersion, String idempotencyKey, String requestHash) {
            if (feedback.version() < expectedVersion) throw new IllegalStateException("version regressed");
            aggregate = feedback;
            key = idempotencyKey;
            hash = requestHash;
            updateCount.incrementAndGet();
            result = new FeedbackLifecycleResult(feedback.id(), feedback.version(), false);
            feedback.clearEvents();
            return result;
        }
    }
}
