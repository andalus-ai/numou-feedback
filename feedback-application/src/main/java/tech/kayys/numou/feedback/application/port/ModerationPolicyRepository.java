package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Tenant-scoped storage; append a revision with optimistic concurrency. */
public interface ModerationPolicyRepository {
    Optional<ModerationPolicy> find(TenantId tenantId, UUID policyId);

    /** Inserts version 1 or appends expectedVersion + 1 atomically; stale writes fail. */
    ModerationPolicy saveNextVersion(ModerationPolicy policy, int expectedVersion);

    /** Returns immutable revisions newest-first, scoped to one tenant and policy. */
    default List<ModerationPolicy> findHistory(TenantId tenantId, UUID policyId, int limit, int offset) {
        return List.of();
    }

    /**
     * Returns current enabled revisions whose declared scope can match the trusted target context.
     * Implementations must constrain by tenant and effective period in the database.
     */
    default List<ModerationPolicy> findApplicable(TenantId tenantId, String groupId,
            String contentType, ModerationTargetType targetType, Instant evaluatedAt) {
        return List.of();
    }
}
