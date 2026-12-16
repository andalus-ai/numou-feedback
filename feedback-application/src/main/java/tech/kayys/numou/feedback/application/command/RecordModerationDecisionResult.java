package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.moderation.ModerationDecision;

import java.util.Objects;

/** Persisted decision outcome; replay is explicit for callers and telemetry. */
public record RecordModerationDecisionResult(ModerationDecision decision, boolean replayed) {
    public RecordModerationDecisionResult {
        Objects.requireNonNull(decision, "decision cannot be null");
    }

    public RecordModerationDecisionResult asReplay() {
        return replayed ? this : new RecordModerationDecisionResult(decision, true);
    }
}
