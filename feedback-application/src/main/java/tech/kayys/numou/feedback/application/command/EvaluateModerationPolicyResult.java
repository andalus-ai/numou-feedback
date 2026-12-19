package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyEvaluation;
import java.util.Optional;

/** Empty evaluation means no enabled policy matched the trusted target scope. */
public record EvaluateModerationPolicyResult(Optional<ModerationPolicyEvaluation> evaluation) {
    public EvaluateModerationPolicyResult {
        evaluation = evaluation == null ? Optional.empty() : evaluation;
    }
}
