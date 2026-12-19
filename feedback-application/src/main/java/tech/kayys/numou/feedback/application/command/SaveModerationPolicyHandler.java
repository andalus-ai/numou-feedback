package tech.kayys.numou.feedback.application.command;
import tech.kayys.numou.feedback.application.port.ModerationPolicyAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import java.util.Objects;
/** Authorizes before tenant-scoped persistence and appends policy revisions with CAS. */
public final class SaveModerationPolicyHandler {
    private final ModerationPolicyRepository repository;
    private final ModerationPolicyAccessPolicy accessPolicy;
    public SaveModerationPolicyHandler(ModerationPolicyRepository repository, ModerationPolicyAccessPolicy accessPolicy) {
        this.repository = Objects.requireNonNull(repository, "repository cannot be null");
        this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy cannot be null");
    }
    public SaveModerationPolicyResult handle(SaveModerationPolicyCommand command) {
        Objects.requireNonNull(command, "command cannot be null");
        Objects.requireNonNull(command.tenantId(), "tenantId is required");
        Objects.requireNonNull(command.policy(), "policy is required");
        if (command.actorId() == null || command.actorId().isBlank() || command.actorId().trim().length() > 200)
            throw new IllegalArgumentException("actorId must contain 1..200 characters");
        if (!command.tenantId().equals(command.policy().tenantId()))
            throw new SecurityException("Policy tenant must match trusted tenant context");
        if (command.expectedVersion() < 0) throw new IllegalArgumentException("expectedVersion cannot be negative");
        String actor = command.actorId().trim();
        if (!accessPolicy.mayManage(command.tenantId(), actor, command.policy()))
            throw new SecurityException("Actor is not permitted to manage moderation policies");
        int actual = repository.find(command.tenantId(), command.policy().policyId()).map(p -> p.version()).orElse(0);
        if (actual != command.expectedVersion()) throw new IllegalStateException("Moderation policy version conflict");
        if (command.policy().version() != actual + 1)
            throw new IllegalArgumentException("Policy version must be expectedVersion + 1");
        return new SaveModerationPolicyResult(repository.saveNextVersion(command.policy(), actual));
    }
}
