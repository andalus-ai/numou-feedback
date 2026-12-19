package tech.kayys.numou.feedback.application.query;

import tech.kayys.numou.feedback.application.port.ModerationPolicyHistoryAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Bounded, newest-first immutable policy revision history. */
public final class ListModerationPolicyRevisionsHandler {
    private final ModerationPolicyRepository repository;
    private final ModerationPolicyHistoryAccessPolicy access;
    public ListModerationPolicyRevisionsHandler(ModerationPolicyRepository repository, ModerationPolicyHistoryAccessPolicy access) {
        this.repository = Objects.requireNonNull(repository);
        this.access = Objects.requireNonNull(access);
    }
    public Result handle(TenantId tenant, String actor, UUID policyId, int limit, int offset) {
        Objects.requireNonNull(tenant, "tenant is required");
        Objects.requireNonNull(policyId, "policyId is required");
        if (actor == null || actor.isBlank() || actor.trim().length() > 200)
            throw new IllegalArgumentException("actorId must contain 1..200 characters");
        if (limit < 1 || limit > 100 || offset < 0 || offset > 100000)
            throw new IllegalArgumentException("pagination is outside supported bounds");
        if (!access.mayRead(tenant, actor.trim(), policyId))
            throw new SecurityException("Actor is not permitted to read moderation policy history");
        List<ModerationPolicy> rows = repository.findHistory(tenant, policyId, limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new Result(hasMore ? rows.subList(0, limit) : rows, hasMore, limit, offset);
    }
    public record Result(List<ModerationPolicy> revisions, boolean hasMore, int limit, int offset) {
        public Result { revisions = List.copyOf(revisions); }
    }
}
