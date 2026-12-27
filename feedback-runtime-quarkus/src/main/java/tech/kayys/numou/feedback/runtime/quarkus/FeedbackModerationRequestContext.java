package tech.kayys.numou.feedback.runtime.quarkus;

import tech.kayys.numou.foundation.domain.tenant.TenantId;

/**
 * Host-supplied authenticated request context.
 *
 * Implementations must derive moderatorId from the authenticated principal and tenantId
 * from the trusted active-tenant resolver. Never bind either value from request headers,
 * query parameters or JSON. Throw SecurityException when no authenticated moderation
 * context is available.
 */
public interface FeedbackModerationRequestContext {
    TenantId tenantId();
    String moderatorId();

    /** Canonical host principal type; service identities must not impersonate a human approver. */
    default String moderatorActorType() { return "unknown"; }
}
