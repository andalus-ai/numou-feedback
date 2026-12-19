package tech.kayys.numou.feedback.application.command;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
/** Tenant and actor are populated from trusted host context, never client identity fields. */
public record SaveModerationPolicyCommand(TenantId tenantId, String actorId,
        ModerationPolicy policy, int expectedVersion) { }
