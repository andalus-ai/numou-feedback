package tech.kayys.numou.feedback.runtime.quarkus;

import tech.kayys.numou.foundation.domain.tenant.TenantId;

/**
 * Host-supplied identity for a Workflow callback after cryptographic/authentication verification.
 * Implementations must resolve tenant and principal from the authenticated service identity,
 * never from callback JSON or caller-controlled headers. callbackVerified must be true only after
 * the host's configured OIDC/JWT or mTLS trust checks have succeeded.
 */
public interface WorkflowCallbackRequestContext {
    TenantId tenantId();
    String workflowPrincipal();

    /** Fail closed unless the host explicitly confirms its callback authentication checks. */
    default boolean callbackVerified() { return false; }
}
