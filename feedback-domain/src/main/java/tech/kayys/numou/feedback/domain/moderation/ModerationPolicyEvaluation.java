package tech.kayys.numou.feedback.domain.moderation;
import java.util.Objects;
import java.util.UUID;
/** Privacy-safe result; deliberately contains no submitted content or respondent data. */
public record ModerationPolicyEvaluation(UUID policyId, int policyVersion,
        ModerationPolicyDisposition disposition, int riskScore, int confidenceBasisPoints) {
    public ModerationPolicyEvaluation {
        Objects.requireNonNull(policyId, "policyId cannot be null");
        Objects.requireNonNull(disposition, "disposition cannot be null");
        if (policyVersion < 1) throw new IllegalArgumentException("policyVersion must be positive");
        if (riskScore < 0 || riskScore > 100) throw new IllegalArgumentException("riskScore must be 0..100");
        if (confidenceBasisPoints < 0 || confidenceBasisPoints > 10000)
            throw new IllegalArgumentException("confidenceBasisPoints must be 0..10000");
    }
}
