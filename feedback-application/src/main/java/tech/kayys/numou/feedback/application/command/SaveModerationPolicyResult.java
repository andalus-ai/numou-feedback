package tech.kayys.numou.feedback.application.command;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import java.util.Objects;
public record SaveModerationPolicyResult(ModerationPolicy policy) {
    public SaveModerationPolicyResult { Objects.requireNonNull(policy, "policy cannot be null"); }
}
