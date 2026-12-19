package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.application.port.ModerationPolicyExecutionAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyExecutionRepository;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyDisposition;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyExecution;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Evaluates a trusted signal and durably schedules its outcome without calling remote services. */
public final class ExecuteModerationPolicyHandler {
    private final EvaluateModerationPolicyHandler evaluator;
    private final ModerationPolicyRepository policies;
    private final ModerationPolicyExecutionRepository executions;
    private final ModerationPolicyExecutionAccessPolicy access;

    public ExecuteModerationPolicyHandler(EvaluateModerationPolicyHandler evaluator,
            ModerationPolicyRepository policies, ModerationPolicyExecutionRepository executions,
            ModerationPolicyExecutionAccessPolicy access) {
        this.evaluator = Objects.requireNonNull(evaluator);
        this.policies = Objects.requireNonNull(policies);
        this.executions = Objects.requireNonNull(executions);
        this.access = Objects.requireNonNull(access);
    }

    public ModerationPolicyExecutionResult handle(ExecuteModerationPolicyCommand c) {
        Objects.requireNonNull(c, "command cannot be null");
        TenantId tenant = Objects.requireNonNull(c.tenantId(), "tenantId is required");
        String actor = required(c.actorId(), "actorId", 200);
        Objects.requireNonNull(c.feedbackId(), "feedbackId is required");
        Objects.requireNonNull(c.targetType(), "targetType is required");
        String target = required(c.targetId(), "targetId", 200);
        String key = required(c.idempotencyKey(), "idempotencyKey", 200);
        Instant at = Objects.requireNonNull(c.evaluatedAt(), "evaluatedAt is required");
        if (c.expectedResourceVersion() < 0) throw new IllegalArgumentException("expectedResourceVersion cannot be negative");
        if (!access.mayExecute(tenant, actor, c.feedbackId(), c.targetType(), target))
            throw new SecurityException("Actor is not permitted to execute moderation policy");
        String fingerprint = fingerprint(c, actor, target, key);
        var replay = executions.findResult(tenant, key, fingerprint);
        if (replay.isPresent()) return replay.get().asReplay();

        var evaluated = evaluator.handle(new EvaluateModerationPolicyCommand(tenant,
                c.trustedGroupId(), c.trustedContentType(), c.targetType(), c.riskScore(),
                c.confidenceBasisPoints(), at));
        if (evaluated.evaluation().isEmpty()) {
            return new ModerationPolicyExecutionResult(UUID.nameUUIDFromBytes(
                    (tenant.value() + ":" + key).getBytes(StandardCharsets.UTF_8)),
                    ModerationPolicyDisposition.NO_MATCH, c.expectedResourceVersion(), false);
        }
        var evaluation = evaluated.evaluation().orElseThrow();
        var policy = policies.find(tenant, evaluation.policyId())
                .orElseThrow(() -> new IllegalStateException("Selected moderation policy revision is no longer current"));
        if (policy.version() != evaluation.policyVersion())
            throw new IllegalStateException("Selected moderation policy changed during evaluation; retry");
        var execution = new ModerationPolicyExecution(UUID.randomUUID(), tenant, c.feedbackId(),
                c.targetType(), target, actor, evaluation, policy.requiredApprovals(),
                c.expectedResourceVersion(), at);
        return executions.executeAtomically(execution, key, fingerprint);
    }

    private static String fingerprint(ExecuteModerationPolicyCommand c, String actor, String target, String key) {
        String[] fields = { c.feedbackId().toString(), c.targetType().name(), target, actor,
                c.trustedGroupId() == null ? "" : c.trustedGroupId(),
                c.trustedContentType() == null ? "" : c.trustedContentType(),
                Integer.toString(c.riskScore()), Integer.toString(c.confidenceBasisPoints()),
                Long.toString(c.expectedResourceVersion()), c.evaluatedAt().toString() };
        StringBuilder canonical = new StringBuilder();
        for (String field : fields) canonical.append(field.length()).append(':').append(field);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max)
            throw new IllegalArgumentException(field + " must contain 1.." + max + " characters");
        return value.trim();
    }
}
