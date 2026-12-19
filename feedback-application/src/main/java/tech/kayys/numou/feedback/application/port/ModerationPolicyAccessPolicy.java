package tech.kayys.numou.feedback.application.port;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
/** Host Identity/Security-backed authorization for policy administration. */
@FunctionalInterface
public interface ModerationPolicyAccessPolicy {
    boolean mayManage(TenantId tenantId, String actorId, ModerationPolicy proposedPolicy);
}
