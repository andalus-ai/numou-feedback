package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyDisposition;
import java.util.Objects;
import java.util.UUID;

/** Result of a durable policy execution; replay is explicit. */
public record ModerationPolicyExecutionResult(UUID executionId, ModerationPolicyDisposition disposition,
        long resultingResourceVersion, boolean replayed) {
    public ModerationPolicyExecutionResult {
        Objects.requireNonNull(executionId, "executionId cannot be null");
        Objects.requireNonNull(disposition, "disposition cannot be null");
        if (resultingResourceVersion < 0) throw new IllegalArgumentException("resultingResourceVersion cannot be negative");
    }
    public ModerationPolicyExecutionResult asReplay() {
        return replayed ? this : new ModerationPolicyExecutionResult(executionId, disposition, resultingResourceVersion, true);
    }
}
