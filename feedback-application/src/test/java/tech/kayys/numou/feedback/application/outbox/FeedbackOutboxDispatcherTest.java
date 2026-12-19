package tech.kayys.numou.feedback.application.outbox;

import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class FeedbackOutboxDispatcherTest {
    private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");

    @Test void acknowledgesOnlyAfterHandlerSucceeds() {
        var store = new RecordingStore(message(0));
        var calls = new AtomicInteger();
        FeedbackOutboxEventHandler handler = new FeedbackOutboxEventHandler() {
            public boolean supports(String type) { return true; }
            public void deliver(FeedbackOutboxMessage ignored) { calls.incrementAndGet(); }
        };
        dispatcher(store, List.of(handler)).dispatchBatch(10);
        assertEquals(1, calls.get());
        assertEquals(1, store.published.get());
        assertEquals(0, store.failures.get());
    }

    @Test void failedWorkflowDeliveryIsRetriedWithStableMessageIdentityAndNoAcknowledgement() {
        var message = message(0);
        var store = new RecordingStore(message);
        var attempts = new AtomicInteger();
        FeedbackOutboxEventHandler handler = new FeedbackOutboxEventHandler() {
            public boolean supports(String type) { return true; }
            public void deliver(FeedbackOutboxMessage delivered) {
                assertEquals(message.eventId(), delivered.eventId());
                if (attempts.incrementAndGet() == 1) throw new IllegalStateException("response lost");
            }
        };
        dispatcher(store, List.of(handler)).dispatchBatch(10);
        assertEquals(0, store.published.get());
        assertEquals(1, store.failures.get());
        assertEquals(NOW.plusSeconds(30), store.retryAt);
    }

    @Test void unknownEventIsNotSilentlyAcknowledgedAndIsDeadLetteredAtLimit() {
        var store = new RecordingStore(message(2));
        dispatcher(store, List.of()).dispatchBatch(10);
        assertEquals(0, store.published.get());
        assertEquals(1, store.failures.get());
        assertEquals(1, store.deadLetterMetrics.get());
    }

    private static FeedbackOutboxDispatcher dispatcher(RecordingStore store,
            List<FeedbackOutboxEventHandler> handlers) {
        return new FeedbackOutboxDispatcher(store, handlers, new FeedbackOutboxMetrics() {
            public void claimed(String type) { }
            public void delivered(String type, Duration latency) { }
            public void retried(String type, int attempt) { }
            public void deadLettered(String type) { store.deadLetterMetrics.incrementAndGet(); }
        }, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(60),
                Duration.ofSeconds(30), Duration.ofHours(1), 3);
    }

    private static FeedbackOutboxMessage message(int attempts) {
        return new FeedbackOutboxMessage(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "feedback.moderation-escalation-requested.v1", 1,
                "{\"executionId\":\"safe-id\"}", NOW, attempts, UUID.randomUUID());
    }

    private static final class RecordingStore implements FeedbackOutboxStore {
        final FeedbackOutboxMessage message;
        final AtomicInteger published = new AtomicInteger();
        final AtomicInteger failures = new AtomicInteger();
        final AtomicInteger deadLetterMetrics = new AtomicInteger();
        Instant retryAt;
        RecordingStore(FeedbackOutboxMessage message) { this.message = message; }
        public List<FeedbackOutboxMessage> claimPending(Instant now, Instant leaseUntil, int limit) {
            return List.of(message);
        }
        public void markPublished(UUID eventId, UUID token, Instant at) { published.incrementAndGet(); }
        public void recordFailure(UUID eventId, UUID token, String error, Instant next, int max) {
            failures.incrementAndGet(); retryAt = next;
        }
    }
}
