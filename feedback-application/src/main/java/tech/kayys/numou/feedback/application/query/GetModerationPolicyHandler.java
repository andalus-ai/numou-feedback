package tech.kayys.numou.feedback.application.query;

import tech.kayys.numou.feedback.application.port.ModerationPolicyHistoryAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Tenant-scoped current-policy read; authorization is checked before repository access. */
public final class GetModerationPolicyHandler {
    private final ModerationPolicyRepository repository;
    private final ModerationPolicyHistoryAccessPolicy access;
    public GetModerationPolicyHandler(ModerationPolicyRepository repository, ModerationPolicyHistoryAccessPolicy access) {
        this.repository = Objects.requireNonNull(repository);
        this.access = Objects.requireNonNull(access);
    }
    public Optional<ModerationPolicy> handle(TenantId tenant, String actor, UUID policyId) {
        Objects.requireNonNull(tenant, "tenant is required");
        Objects.requireNonNull(policyId, "policyId is required");
        if (actor == null || actor.isBlank() || actor.trim().length() > 200)
            throw new IllegalArgumentException("actorId must contain 1..200 characters");
        String trustedActor = actor.trim();
        if (!access.mayRead(tenant, trustedActor, policyId))
            throw new SecurityException("Actor is not permitted to read moderation policy");
        return repository.find(tenant, policyId);
    }
}
