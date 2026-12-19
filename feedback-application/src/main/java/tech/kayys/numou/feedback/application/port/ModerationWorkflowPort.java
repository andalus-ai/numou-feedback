package tech.kayys.numou.feedback.application.port;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyEvaluation;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.UUID;
/** Outbound escalation contract for Numou Workflow; never carries submitted content or PII. */
@FunctionalInterface
public interface ModerationWorkflowPort {
    void requestEscalation(TenantId tenantId, UUID feedbackId, ModerationTargetType targetType,
            String targetId, ModerationPolicyEvaluation evaluation, int requiredApprovals, String correlationKey);
}
