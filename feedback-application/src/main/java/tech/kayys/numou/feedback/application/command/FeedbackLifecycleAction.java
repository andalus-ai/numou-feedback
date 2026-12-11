package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.Feedback;
import tech.kayys.numou.feedback.domain.FeedbackPriority;

import java.time.Instant;
import java.util.Objects;

/** Explicit, versioned command vocabulary for staff lifecycle operations. */
public enum FeedbackLifecycleAction {
    TRIAGE, ACCEPT, REJECT, MARK_DUPLICATE, START_WORK, BEGIN_REVIEW,
    RESOLVE, CLOSE, REOPEN, CHANGE_PRIORITY;

    public void apply(Feedback feedback, FeedbackPriority priority, Instant occurredAt) {
        Objects.requireNonNull(feedback, "feedback cannot be null");
        Objects.requireNonNull(occurredAt, "occurredAt cannot be null");
        switch (this) {
            case TRIAGE -> feedback.triage(occurredAt);
            case ACCEPT -> feedback.accept(occurredAt);
            case REJECT -> feedback.reject(occurredAt);
            case MARK_DUPLICATE -> feedback.markDuplicate(occurredAt);
            case START_WORK -> feedback.startWork(occurredAt);
            case BEGIN_REVIEW -> feedback.beginReview(occurredAt);
            case RESOLVE -> feedback.resolve(occurredAt);
            case CLOSE -> feedback.close(occurredAt);
            case REOPEN -> feedback.reopen(occurredAt);
            case CHANGE_PRIORITY -> feedback.changePriority(
                    Objects.requireNonNull(priority, "priority is required for CHANGE_PRIORITY"), occurredAt);
        }
    }
}
