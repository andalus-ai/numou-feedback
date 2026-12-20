package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.UUID;

/**
 * Host-provided Workflow integration. createOrGetTask MUST be idempotent by eventId:
 * a retry after a lost response must return the original task, never create a duplicate.
 */
@FunctionalInterface
public interface ModerationWorkflowDeliveryPort {
    UUID createOrGetTask(TenantId tenantId, UUID eventId, String eventType, String privacySafePayload);
}
