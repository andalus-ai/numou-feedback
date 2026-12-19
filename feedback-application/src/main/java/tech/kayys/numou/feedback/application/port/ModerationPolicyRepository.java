package tech.kayys.numou.feedback.application.port;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.Optional;
import java.util.UUID;
/** Tenant-scoped storage; append a revision with optimistic concurrency. */
public interface ModerationPolicyRepository {
    Optional<ModerationPolicy> find(TenantId tenantId, UUID policyId);
    /** Inserts version 1 or appends expectedVersion + 1 atomically; stale writes fail. */
    ModerationPolicy saveNextVersion(ModerationPolicy policy, int expectedVersion);
}
