package tech.kayys.numou.feedback.application.query;

import tech.kayys.numou.feedback.domain.moderation.ModerationDecision;

import java.util.List;

/** A bounded, newest-first moderation audit page. */
public record ListModerationHistoryResult(List<ModerationDecision> decisions,
                                          boolean hasMore, int nextOffset) {
    public ListModerationHistoryResult {
        decisions = List.copyOf(decisions);
        if (nextOffset < 0) throw new IllegalArgumentException("nextOffset cannot be negative");
    }
}
