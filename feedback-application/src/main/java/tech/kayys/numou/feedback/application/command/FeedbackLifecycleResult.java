package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.FeedbackId;

/** Stable outcome persisted with the idempotency key. */
public record FeedbackLifecycleResult(FeedbackId feedbackId, int version, boolean replayed) {
    public FeedbackLifecycleResult {
        if (feedbackId == null) throw new NullPointerException("feedbackId cannot be null");
        if (version < 0) throw new IllegalArgumentException("version cannot be negative");
    }

    public FeedbackLifecycleResult asReplay() {
        return replayed ? this : new FeedbackLifecycleResult(feedbackId, version, true);
    }
}
