package tech.kayys.numou.feedback.application.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Host-scheduled, at-least-once outbox dispatcher. Handlers execute after claimPending has
 * committed its lease; acknowledgements are written only after the downstream call succeeds.
 */
public final class FeedbackOutboxDispatcher {
    private final FeedbackOutboxStore store;
    private final List<FeedbackOutboxEventHandler> handlers;
    private final FeedbackOutboxMetrics metrics;
    private final Clock clock;
    private final Duration leaseDuration;
    private final Duration baseRetryDelay;
    private final Duration maximumRetryDelay;
    private final int maximumAttempts;

    public FeedbackOutboxDispatcher(FeedbackOutboxStore store, List<FeedbackOutboxEventHandler> handlers,
            FeedbackOutboxMetrics metrics, Clock clock, Duration leaseDuration, Duration baseRetryDelay,
            Duration maximumRetryDelay, int maximumAttempts) {
        this.store = Objects.requireNonNull(store, "store cannot be null");
        this.handlers = List.copyOf(Objects.requireNonNull(handlers, "handlers cannot be null"));
        this.metrics = Objects.requireNonNull(metrics, "metrics cannot be null");
        this.clock = Objects.requireNonNull(clock, "clock cannot be null");
        this.leaseDuration = positive(leaseDuration, "leaseDuration");
        this.baseRetryDelay = positive(baseRetryDelay, "baseRetryDelay");
        this.maximumRetryDelay = positive(maximumRetryDelay, "maximumRetryDelay");
        if (maximumRetryDelay.compareTo(baseRetryDelay) < 0)
            throw new IllegalArgumentException("maximumRetryDelay must be >= baseRetryDelay");
        if (maximumAttempts < 1) throw new IllegalArgumentException("maximumAttempts must be positive");
        this.maximumAttempts = maximumAttempts;
    }

    public int dispatchBatch(int limit) {
        Instant claimedAt = clock.instant();
        List<FeedbackOutboxMessage> messages =
                store.claimPending(claimedAt, claimedAt.plus(leaseDuration), limit);
        for (FeedbackOutboxMessage message : messages) dispatchOne(message);
        return messages.size();
    }

    private void dispatchOne(FeedbackOutboxMessage message) {
        Instant started = clock.instant();
        metrics.claimed(message.eventType());
        try {
            FeedbackOutboxEventHandler handler = handlers.stream()
                    .filter(candidate -> candidate.supports(message.eventType()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No handler registered for outbox event type"));
            handler.deliver(message);
            store.markPublished(message.eventId(), message.leaseToken(), clock.instant());
            metrics.delivered(message.eventType(), Duration.between(started, clock.instant()));
        } catch (RuntimeException failure) {
            int nextAttempt = message.attempts() + 1;
            Instant retryAt = clock.instant().plus(retryDelay(nextAttempt));
            // Persist only the exception class; exception messages may contain payload or PII.
            store.recordFailure(message.eventId(), message.leaseToken(),
                    failure.getClass().getSimpleName(), retryAt, maximumAttempts);
            if (nextAttempt >= maximumAttempts) metrics.deadLettered(message.eventType());
            else metrics.retried(message.eventType(), nextAttempt);
        }
    }

    private Duration retryDelay(int attempt) {
        int shift = Math.min(Math.max(attempt - 1, 0), 30);
        long multiplier = 1L << shift;
        try {
            Duration delay = baseRetryDelay.multipliedBy(multiplier);
            return delay.compareTo(maximumRetryDelay) > 0 ? maximumRetryDelay : delay;
        } catch (ArithmeticException overflow) {
            return maximumRetryDelay;
        }
    }

    private static Duration positive(Duration value, String name) {
        Objects.requireNonNull(value, name + " cannot be null");
        if (value.isZero() || value.isNegative()) throw new IllegalArgumentException(name + " must be positive");
        return value;
    }
}
