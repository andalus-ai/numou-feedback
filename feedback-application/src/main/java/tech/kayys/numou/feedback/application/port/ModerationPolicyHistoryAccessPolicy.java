package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.UUID;

/** Host Identity/Security-backed authorization for policy reads and revision history. */
@FunctionalInterface
public interface ModerationPolicyHistoryAccessPolicy {
    boolean mayRead(TenantId tenantId, String actorId, UUID policyId);
}
