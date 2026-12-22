package tech.kayys.numou.feedback.application.handler;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.command.ModerationWorkflowTaskSyncResult;
import tech.kayys.numou.feedback.application.command.SynchronizeModerationWorkflowTaskCommand;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowCallbackAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowTaskRepository;
import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class SynchronizeModerationWorkflowTaskHandlerTest {
    @Test void authorizesBeforeRepositoryAccessAndPassesTenantScopedCallback() {
        UUID tenantId = UUID.randomUUID(), taskId = UUID.randomUUID(), callbackId = UUID.randomUUID();
        AtomicBoolean authorized = new AtomicBoolean();
        AtomicBoolean accessed = new AtomicBoolean();
        ModerationWorkflowCallbackAccessPolicy access = (tenant, principal) -> {
            assertEquals(TenantId.of(tenantId), tenant);
            assertEquals("workflow-service", principal);
            authorized.set(true);
        };
        ModerationWorkflowTaskRepository repository = new ModerationWorkflowTaskRepository() {
            public void registerAcceptedTask(TenantId t, UUID e, UUID source, UUID task, Instant at) { }
            public ModerationWorkflowTaskSyncResult applyCallback(TenantId t, UUID task, UUID callback,
                    long version, WorkflowTaskStatus status, Instant at, String fingerprint) {
                assertTrue(authorized.get(), "authorization must precede repository access");
                accessed.set(true);
                assertEquals(TenantId.of(tenantId), t);
                assertEquals(taskId, task);
                assertEquals(callbackId, callback);
                assertEquals(64, fingerprint.length());
                return new ModerationWorkflowTaskSyncResult(task, status, version,
                        ModerationWorkflowTaskSyncResult.Outcome.APPLIED);
            }
        };
        var handler = new SynchronizeModerationWorkflowTaskHandler(access, repository);
        var result = handler.handle(new SynchronizeModerationWorkflowTaskCommand(
                TenantId.of(tenantId), "workflow-service", taskId, callbackId, 2,
                WorkflowTaskStatus.IN_PROGRESS, Instant.parse("2026-12-20T00:00:00Z")));
        assertTrue(accessed.get());
        assertEquals(ModerationWorkflowTaskSyncResult.Outcome.APPLIED, result.outcome());
    }

    @Test void deniedWorkflowPrincipalCannotProbeTaskExistence() {
        AtomicBoolean accessed = new AtomicBoolean();
        var handler = new SynchronizeModerationWorkflowTaskHandler((tenant, principal) -> {
            throw new SecurityException("denied");
        }, new ModerationWorkflowTaskRepository() {
            public void registerAcceptedTask(TenantId t, UUID e, UUID source, UUID task, Instant at) { }
            public ModerationWorkflowTaskSyncResult applyCallback(TenantId t, UUID task, UUID callback,
                    long version, WorkflowTaskStatus status, Instant at, String fingerprint) {
                accessed.set(true);
                throw new AssertionError("repository must not be reached");
            }
        });
        assertThrows(SecurityException.class, () -> handler.handle(new SynchronizeModerationWorkflowTaskCommand(
                TenantId.of(UUID.randomUUID()), "untrusted", UUID.randomUUID(), UUID.randomUUID(),
                1, WorkflowTaskStatus.CREATED, Instant.now())));
        assertFalse(accessed.get());
    }
}
