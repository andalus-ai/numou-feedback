package tech.kayys.numou.feedback.application.outbox;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowDeliveryPort;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowTaskRepository;
import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ModerationWorkflowOutboxHandlerTest {
    @Test void routesOnlyWorkflowRequestsAndPersistsCorrelationAfterIdempotentCreateOrGet() {
        UUID tenantId = UUID.randomUUID(), eventId = UUID.randomUUID(), taskId = UUID.randomUUID();
        AtomicReference<TenantId> tenantSeen = new AtomicReference<>();
        AtomicReference<UUID> eventSeen = new AtomicReference<>(), registeredTask = new AtomicReference<>();
        AtomicReference<String> typeSeen = new AtomicReference<>();
        ModerationWorkflowDeliveryPort workflow = (tenant, event, type, payload) -> {
            tenantSeen.set(tenant); eventSeen.set(event); typeSeen.set(type);
            assertEquals("{\"feedbackId\":\"opaque-id\"}", payload);
            return taskId;
        };
        ModerationWorkflowTaskRepository tasks = new ModerationWorkflowTaskRepository() {
            public void registerAcceptedTask(TenantId tenant, UUID execution, UUID source, UUID task, Instant at) {
                assertEquals(TenantId.of(tenantId), tenant);
                assertEquals(eventId, execution);
                assertEquals(eventId, source);
                registeredTask.set(task);
            }
            public tech.kayys.numou.feedback.application.command.ModerationWorkflowTaskSyncResult applyCallback(
                    TenantId tenant, UUID task, UUID callback, long version, WorkflowTaskStatus status,
                    Instant at, String fingerprint) { throw new UnsupportedOperationException(); }
        };
        var handler = new ModerationWorkflowOutboxHandler(workflow, tasks,
                Clock.fixed(Instant.parse("2026-12-20T00:00:00Z"), ZoneOffset.UTC));
        var message = new FeedbackOutboxMessage(eventId, tenantId, UUID.randomUUID(),
                ModerationWorkflowOutboxHandler.ESCALATION_REQUESTED, 1,
                "{\"feedbackId\":\"opaque-id\"}", Instant.now(), 0, UUID.randomUUID());

        assertTrue(handler.supports(message.eventType()));
        handler.deliver(message);
        assertEquals(TenantId.of(tenantId), tenantSeen.get());
        assertEquals(eventId, eventSeen.get());
        assertEquals(message.eventType(), typeSeen.get());
        assertEquals(taskId, registeredTask.get());
        assertFalse(handler.supports("feedback.moderation-decision-recorded.v2"));
        assertThrows(IllegalArgumentException.class, () -> handler.deliver(
                new FeedbackOutboxMessage(eventId, tenantId, UUID.randomUUID(),
                        "feedback.moderation-decision-recorded.v2", 2, "{}", Instant.now(), 0, UUID.randomUUID())));
    }
}
