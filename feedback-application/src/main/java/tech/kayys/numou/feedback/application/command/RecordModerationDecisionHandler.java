package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.application.port.ModerationAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationDecisionRepository;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.moderation.ModerationDecision;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyEvaluation;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Authorizes, fingerprints and delegates an atomic tenant-scoped moderation decision. */
public final class RecordModerationDecisionHandler {
    private final ModerationDecisionRepository repository;
    private final ModerationAccessPolicy accessPolicy;

    public RecordModerationDecisionHandler(ModerationDecisionRepository repository,
                                           ModerationAccessPolicy accessPolicy) {
        this.repository = Objects.requireNonNull(repository, "repository cannot be null");
        this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy cannot be null");
    }

    public RecordModerationDecisionResult handle(RecordModerationDecisionCommand command) {
        Objects.requireNonNull(command, "command cannot be null");
        TenantId tenantId = Objects.requireNonNull(command.tenantId(), "tenantId is required");
        String moderatorId = require(command.moderatorId(), "moderatorId");
        if (moderatorId.length() > 200) throw new IllegalArgumentException("moderatorId exceeds 200 characters");
        Objects.requireNonNull(command.feedbackId(), "feedbackId is required");
        Objects.requireNonNull(command.targetType(), "targetType is required");
        String targetId = require(command.targetId(), "targetId");
        if (targetId.length() > 200) throw new IllegalArgumentException("targetId exceeds 200 characters");
        Objects.requireNonNull(command.action(), "action is required");
        Objects.requireNonNull(command.reasonCode(), "reasonCode is required");
        Objects.requireNonNull(command.decidedAt(), "decidedAt is required");
        String key = require(command.idempotencyKey(), "idempotencyKey");
        if (key.length() > 200) throw new IllegalArgumentException("idempotencyKey exceeds 200 characters");
        if (command.expectedResourceVersion() < 0)
            throw new IllegalArgumentException("expectedResourceVersion cannot be negative");

        if (!accessPolicy.mayModerate(tenantId, moderatorId, command.feedbackId(),
                command.targetType(), targetId, command.action())) {
            throw new SecurityException("Actor is not permitted to moderate this Feedback target");
        }

        String fingerprint = fingerprint(command, moderatorId, targetId);
        var previous = repository.findResult(tenantId, key, fingerprint);
        if (previous.isPresent()) return previous.get().asReplay();

        ModerationDecision decision = ModerationDecision.record(
                tenantId, command.feedbackId(), command.targetType(), targetId,
                command.action(), command.reasonCode(), new FeedbackActor("staff", moderatorId),
                command.decidedAt(), command.expectedResourceVersion(), command.policyEvaluation(), command.workflowProvenance());
        return repository.recordAtomically(decision, key, fingerprint);
    }

    private static String fingerprint(RecordModerationDecisionCommand command,
                                      String moderatorId, String targetId) {
        ModerationPolicyEvaluation evaluation = command.policyEvaluation();
        String[] fields = {
                command.feedbackId().toString(), command.targetType().name(), targetId,
                command.action().name(), command.reasonCode().name(), moderatorId,
                Long.toString(command.expectedResourceVersion()),
                evaluation == null ? "" : evaluation.policyId().toString(),
                evaluation == null ? "" : Integer.toString(evaluation.policyVersion()),
                evaluation == null ? "" : evaluation.disposition().name(),
                evaluation == null ? "" : Integer.toString(evaluation.riskScore()),
                evaluation == null ? "" : Integer.toString(evaluation.confidenceBasisPoints()),
                command.workflowProvenance() == null ? "" : command.workflowProvenance().executionId().toString(),
                command.workflowProvenance() == null ? "" : Integer.toString(command.workflowProvenance().approvalsReceived()),
                command.workflowProvenance() == null ? "" : Integer.toString(command.workflowProvenance().rejectionsReceived()),
                command.workflowProvenance() == null ? "" : Integer.toString(command.workflowProvenance().approvalsRequired()),
                command.workflowProvenance() == null ? "" : command.workflowProvenance().approvalSetFingerprint()
        };
        StringBuilder canonicalBuilder = new StringBuilder();
        for (String field : fields) canonicalBuilder.append(field.length()).append(':').append(field);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonicalBuilder.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value.trim();
    }
}
