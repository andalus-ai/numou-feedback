package tech.kayys.numou.feedback.application.query;

import tech.kayys.numou.feedback.application.port.ModerationDecisionRepository;
import tech.kayys.numou.feedback.application.port.ModerationHistoryAccessPolicy;

import java.util.Objects;

/** Authorizes audit access before querying tenant-scoped moderation history. */
public final class ListModerationHistoryHandler {
    private final ModerationDecisionRepository repository;
    private final ModerationHistoryAccessPolicy accessPolicy;

    public ListModerationHistoryHandler(ModerationDecisionRepository repository,
                                        ModerationHistoryAccessPolicy accessPolicy) {
        this.repository = Objects.requireNonNull(repository, "repository cannot be null");
        this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy cannot be null");
    }

    public ListModerationHistoryResult handle(ListModerationHistoryQuery query) {
        Objects.requireNonNull(query, "query cannot be null");
        Objects.requireNonNull(query.tenantId(), "tenantId is required");
        Objects.requireNonNull(query.feedbackId(), "feedbackId is required");
        if (query.moderatorId() == null || query.moderatorId().isBlank()
                || query.moderatorId().trim().length() > 200) {
            throw new IllegalArgumentException("moderatorId must contain 1..200 characters");
        }
        if (query.limit() < 1 || query.limit() > 100) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        if (query.offset() < 0 || query.offset() > 100_000) {
            throw new IllegalArgumentException("offset must be between 0 and 100000");
        }
        String moderator = query.moderatorId().trim();
        if (!accessPolicy.mayViewHistory(query.tenantId(), moderator, query.feedbackId())) {
            throw new SecurityException("Actor is not permitted to view moderation history");
        }
        var rows = repository.findHistory(query.tenantId(), query.feedbackId(),
                query.limit() + 1, query.offset());
        boolean hasMore = rows.size() > query.limit();
        var page = hasMore ? rows.subList(0, query.limit()) : rows;
        return new ListModerationHistoryResult(page, hasMore,
                hasMore ? query.offset() + page.size() : -1);
    }
}
