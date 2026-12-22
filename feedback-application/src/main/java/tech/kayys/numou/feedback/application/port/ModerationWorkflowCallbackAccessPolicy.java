package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.foundation.domain.tenant.TenantId;

/** Verifies that the authenticated Workflow principal may report task lifecycle for this tenant. */
@FunctionalInterface
public interface ModerationWorkflowCallbackAccessPolicy {
    void authorize(TenantId tenantId, String workflowPrincipal);
}
