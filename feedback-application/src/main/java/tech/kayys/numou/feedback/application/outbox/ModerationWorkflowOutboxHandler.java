package tech.kayys.numou.feedback.application.outbox;

import tech.kayys.numou.feedback.application.port.ModerationWorkflowDeliveryPort;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Set;

/** Routes only moderation escalation/review requests to Workflow; never forwards AUTO_HIDE. */
public final class ModerationWorkflowOutboxHandler implements FeedbackOutboxEventHandler {
    public static final String ESCALATION_REQUESTED = "feedback.moderation-escalation-requested.v1";
    public static final String REVIEW_REQUESTED = "feedback.moderation-review-requested.v1";
    private static final Set<String> SUPPORTED = Set.of(ESCALATION_REQUESTED, REVIEW_REQUESTED);

    private final ModerationWorkflowDeliveryPort workflow;

    public ModerationWorkflowOutboxHandler(ModerationWorkflowDeliveryPort workflow) {
        this.workflow = Objects.requireNonNull(workflow, "workflow cannot be null");
    }

    @Override public boolean supports(String eventType) {
        return SUPPORTED.contains(eventType);
    }

    @Override public void deliver(FeedbackOutboxMessage message) {
        Objects.requireNonNull(message, "message cannot be null");
        if (!supports(message.eventType())) throw new IllegalArgumentException("Unsupported Workflow event type");
        // Tenant comes from the claimed database row, not from untrusted JSON in the payload.
        workflow.createOrGetTask(TenantId.of(message.tenantId()), message.eventId(),
                message.eventType(), message.payload());
    }
}
