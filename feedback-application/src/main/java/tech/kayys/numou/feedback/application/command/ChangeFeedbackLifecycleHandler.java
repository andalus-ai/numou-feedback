package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.application.port.FeedbackLifecycleAccessPolicy;
import tech.kayys.numou.feedback.application.port.FeedbackRepository;
import tech.kayys.numou.feedback.domain.Feedback;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Authorized, tenant-scoped and idempotent lifecycle command handler. */
public final class ChangeFeedbackLifecycleHandler {
    private final FeedbackRepository repository;
    private final FeedbackLifecycleAccessPolicy accessPolicy;

    public ChangeFeedbackLifecycleHandler(FeedbackRepository repository,
                                          FeedbackLifecycleAccessPolicy accessPolicy) {
        this.repository = Objects.requireNonNull(repository, "repository cannot be null");
        this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy cannot be null");
    }

    public FeedbackLifecycleResult handle(ChangeFeedbackLifecycleCommand command) {
        Objects.requireNonNull(command, "command cannot be null");
        TenantId tenantId = Objects.requireNonNull(command.tenantId(), "tenantId is required");
        String actorId = require(command.actorId(), "actorId");
        Objects.requireNonNull(command.feedbackId(), "feedbackId is required");
        Objects.requireNonNull(command.action(), "action is required");
        Objects.requireNonNull(command.occurredAt(), "occurredAt is required");
        String key = require(command.idempotencyKey(), "idempotencyKey");
        if (key.length() > 200) throw new IllegalArgumentException("idempotencyKey exceeds 200 characters");
        if (!accessPolicy.mayManage(tenantId, actorId, command.feedbackId(), command.action())) {
            throw new SecurityException("Actor is not permitted to manage this feedback item");
        }

        String fingerprint = fingerprint(command, actorId);
        var previous = repository.findLifecycleResult(tenantId, key, fingerprint);
        if (previous.isPresent()) {
            if (!previous.get().feedbackId().equals(command.feedbackId())) {
                throw new IllegalStateException("Idempotency key is already bound to another feedback item");
            }
            return previous.get().asReplay();
        }

        Feedback feedback = repository.findById(tenantId, command.feedbackId())
                .orElseThrow(() -> new IllegalArgumentException("Feedback item not found"));
        int expectedVersion = feedback.version();
        command.action().apply(feedback, command.priority(), command.occurredAt());
        return repository.updateLifecycle(feedback, expectedVersion, key, fingerprint);
    }

    private static String fingerprint(ChangeFeedbackLifecycleCommand command, String actorId) {
        String canonical = command.feedbackId() + "|" + command.action().name() + "|"
                + (command.priority() == null ? "" : command.priority().name()) + "|"
                + actorId + "|" + command.occurredAt().toString();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value.trim();
    }
}
