package tech.kayys.numou.feedback.application.outbox;

/** Delivers one allow-listed event type outside the database transaction. */
public interface FeedbackOutboxEventHandler {
    boolean supports(String eventType);
    void deliver(FeedbackOutboxMessage message);
}
