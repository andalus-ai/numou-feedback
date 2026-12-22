package tech.kayys.numou.feedback.application.outbox;

import tech.kayys.numou.feedback.application.port.ModerationWorkflowDeliveryPort;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowTaskRepository;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Clock;
import java.util.Objects;
import java.util.Set;

/** Routes only moderation escalation/review requests to Workflow and persists task correlation. */
public final class ModerationWorkflowOutboxHandler implements FeedbackOutboxEventHandler {
    public static final String ESCALATION_REQUESTED = "feedback.moderation-escalation-requested.v1";
    public static final String REVIEW_REQUESTED = "feedback.moderation-review-requested.v1";
    private static final Set<String> SUPPORTED = Set.of(ESCALATION_REQUESTED, REVIEW_REQUESTED);

    private final ModerationWorkflowDeliveryPort workflow;
    private final ModerationWorkflowTaskRepository tasks;
    private final Clock clock;

    public ModerationWorkflowOutboxHandler(ModerationWorkflowDeliveryPort workflow,
            ModerationWorkflowTaskRepository tasks, Clock clock) {
        this.workflow = Objects.requireNonNull(workflow, "workflow cannot be null");
        this.tasks = Objects.requireNonNull(tasks, "tasks cannot be null");
        this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    }

    @Override public boolean supports(String eventType) { return SUPPORTED.contains(eventType); }

    @Override public void deliver(FeedbackOutboxMessage message) {
        Objects.requireNonNull(message, "message cannot be null");
        if (!supports(message.eventType())) throw new IllegalArgumentException("Unsupported Workflow event type");
        TenantId tenant = TenantId.of(message.tenantId());
        // create-or-get is keyed by this event ID; retries after a lost response recover the same task.
        var taskId = workflow.createOrGetTask(tenant, message.eventId(), message.eventType(), message.payload());
        if (taskId == null) throw new IllegalStateException("Workflow returned no task identifier");
        tasks.registerAcceptedTask(tenant, message.eventId(), message.eventId(), taskId, clock.instant());
    }
}
