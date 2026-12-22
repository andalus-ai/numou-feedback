package tech.kayys.numou.feedback.application.outbox;

import java.time.Duration;

/** Low-cardinality metrics boundary; implementations must not tag tenant or aggregate identifiers. */
public interface FeedbackOutboxMetrics {
    void claimed(String eventType);
    void delivered(String eventType, Duration latency);
    void retried(String eventType, int attempt);
    void deadLettered(String eventType);

    static FeedbackOutboxMetrics noop() {
        return new FeedbackOutboxMetrics() {
            @Override public void claimed(String eventType) { }
            @Override public void delivered(String eventType, Duration latency) { }
            @Override public void retried(String eventType, int attempt) { }
            @Override public void deadLettered(String eventType) { }
        };
    }
}
