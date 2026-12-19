package tech.kayys.numou.feedback.application.outbox;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowDeliveryPort;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ModerationWorkflowOutboxHandlerTest {
    @Test void routesOnlyWorkflowRequestsAndUsesTrustedRowTenantAndEventId() {
        UUID tenantId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        AtomicReference<TenantId> tenantSeen = new AtomicReference<>();
        AtomicReference<UUID> eventSeen = new AtomicReference<>();
        AtomicReference<String> typeSeen = new AtomicReference<>();
        ModerationWorkflowDeliveryPort workflow = (tenant, event, type, payload) -> {
            tenantSeen.set(tenant); eventSeen.set(event); typeSeen.set(type);
            assertEquals("{\"feedbackId\":\"opaque-id\"}", payload);
            return UUID.randomUUID();
        };
        var handler = new ModerationWorkflowOutboxHandler(workflow);
        var message = new FeedbackOutboxMessage(eventId, tenantId, UUID.randomUUID(),
                ModerationWorkflowOutboxHandler.ESCALATION_REQUESTED, 1,
                "{\"feedbackId\":\"opaque-id\"}", Instant.now(), 0, UUID.randomUUID());

        assertTrue(handler.supports(message.eventType()));
        handler.deliver(message);
        assertEquals(TenantId.of(tenantId), tenantSeen.get());
        assertEquals(eventId, eventSeen.get());
        assertEquals(message.eventType(), typeSeen.get());
        assertFalse(handler.supports("feedback.moderation-decision-recorded.v2"));
        assertThrows(IllegalArgumentException.class, () -> handler.deliver(
                new FeedbackOutboxMessage(eventId, tenantId, UUID.randomUUID(),
                        "feedback.moderation-decision-recorded.v2", 2, "{}", Instant.now(), 0, UUID.randomUUID())));
    }
}
