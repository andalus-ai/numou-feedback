package tech.kayys.numou.feedback.application.port;

import tech.kayys.numou.feedback.application.command.ModerationPolicyExecutionResult;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyExecution;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.Optional;

/**
 * Atomic execution boundary. Implementations persist execution audit, idempotency and outbox
 * together; AUTO_HIDE additionally updates the target and appends the moderation decision in
 * that same transaction. No remote Workflow call is permitted here.
 */
public interface ModerationPolicyExecutionRepository {
    Optional<ModerationPolicyExecutionResult> findResult(TenantId tenantId, String idempotencyKey, String fingerprint);
    ModerationPolicyExecutionResult executeAtomically(
            ModerationPolicyExecution execution, String idempotencyKey, String fingerprint);
}
