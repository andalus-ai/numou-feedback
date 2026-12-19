package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyEvaluation;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Selects and evaluates the most specific current policy for trusted target metadata.
 * It deliberately has no moderation-write or workflow side effects.
 */
public final class EvaluateModerationPolicyHandler {
    private final ModerationPolicyRepository repository;

    public EvaluateModerationPolicyHandler(ModerationPolicyRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository cannot be null");
    }

    public EvaluateModerationPolicyResult handle(EvaluateModerationPolicyCommand command) {
        Objects.requireNonNull(command, "command cannot be null");
        Objects.requireNonNull(command.tenantId(), "tenantId is required");
        Objects.requireNonNull(command.targetType(), "targetType is required");
        Objects.requireNonNull(command.evaluatedAt(), "evaluatedAt is required");
        if (command.riskScore() < 0 || command.riskScore() > 100
                || command.confidenceBasisPoints() < 0 || command.confidenceBasisPoints() > 10000) {
            throw new IllegalArgumentException("moderation scores are outside their supported ranges");
        }

        List<ModerationPolicy> matching = repository.findApplicable(command.tenantId(),
                        command.trustedGroupId(), command.trustedContentType(),
                        command.targetType(), command.evaluatedAt()).stream()
                .filter(policy -> policy.matches(command.trustedGroupId(), command.trustedContentType(),
                        command.targetType(), command.evaluatedAt()))
                .toList();
        if (matching.isEmpty()) return new EvaluateModerationPolicyResult(Optional.empty());

        int bestSpecificity = matching.stream().mapToInt(EvaluateModerationPolicyHandler::specificity)
                .max().orElseThrow();
        List<ModerationPolicy> best = matching.stream()
                .filter(policy -> specificity(policy) == bestSpecificity)
                .toList();
        if (best.size() != 1) {
            throw new IllegalStateException("Ambiguous moderation policies share the same scope specificity");
        }

        ModerationPolicy selected = best.get(0);
        ModerationPolicyEvaluation evaluation = selected.evaluate(command.trustedGroupId(),
                command.trustedContentType(), command.targetType(), command.riskScore(),
                command.confidenceBasisPoints(), command.evaluatedAt());
        return new EvaluateModerationPolicyResult(Optional.of(evaluation));
    }

    private static int specificity(ModerationPolicy policy) {
        return (policy.groupId() == null ? 0 : 1) + (policy.contentType() == null ? 0 : 1);
    }
}
