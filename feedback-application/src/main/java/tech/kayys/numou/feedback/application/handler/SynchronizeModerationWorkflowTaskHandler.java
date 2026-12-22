package tech.kayys.numou.feedback.application.handler;

import tech.kayys.numou.feedback.application.command.ModerationWorkflowTaskSyncResult;
import tech.kayys.numou.feedback.application.command.SynchronizeModerationWorkflowTaskCommand;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowCallbackAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowTaskRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Applies authenticated, tenant-scoped Workflow callbacks with idempotency and version fencing. */
public final class SynchronizeModerationWorkflowTaskHandler {
    private final ModerationWorkflowCallbackAccessPolicy accessPolicy;
    private final ModerationWorkflowTaskRepository repository;

    public SynchronizeModerationWorkflowTaskHandler(ModerationWorkflowCallbackAccessPolicy accessPolicy,
            ModerationWorkflowTaskRepository repository) {
        this.accessPolicy = Objects.requireNonNull(accessPolicy, "accessPolicy cannot be null");
        this.repository = Objects.requireNonNull(repository, "repository cannot be null");
    }

    public ModerationWorkflowTaskSyncResult handle(SynchronizeModerationWorkflowTaskCommand command) {
        Objects.requireNonNull(command, "command cannot be null");
        // Authorization must happen before any tenant/task lookup.
        accessPolicy.authorize(command.tenantId(), command.workflowPrincipal());
        return repository.applyCallback(command.tenantId(), command.workflowTaskId(),
                command.callbackEventId(), command.workflowVersion(), command.status(),
                command.occurredAt(), fingerprint(command));
    }

    private static String fingerprint(SynchronizeModerationWorkflowTaskCommand c) {
        String canonical = c.tenantId().value() + "|" + c.workflowPrincipal() + "|" + c.workflowTaskId()
                + "|" + c.workflowVersion() + "|" + c.status().name() + "|" + c.occurredAt();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
