package tech.kayys.numou.feedback.runtime.quarkus;

import io.quarkus.security.Authenticated;
import io.smallrye.common.annotation.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import tech.kayys.numou.feedback.application.command.SynchronizeModerationWorkflowTaskCommand;
import tech.kayys.numou.feedback.application.handler.ApplyModerationWorkflowOutcomeHandler;
import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Authenticated service-to-service Workflow callback boundary.
 * The request body contains event facts only; tenant and principal come from verified host context.
 */
@Authenticated
@Blocking
@ApplicationScoped
@Path("/api/v1/feedback/workflow-callbacks")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class FeedbackWorkflowCallbackResource {
    private static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(5);
    private final ApplyModerationWorkflowOutcomeHandler outcomes;
    private final WorkflowCallbackRequestContext context;
    private final Clock clock;

    @Inject
    public FeedbackWorkflowCallbackResource(ApplyModerationWorkflowOutcomeHandler outcomes,
            WorkflowCallbackRequestContext context, Clock clock) {
        this.outcomes = outcomes;
        this.context = context;
        this.clock = clock;
    }

    @POST
    public Response receive(WorkflowCallbackRequest request) {
        if (request == null) throw new BadRequestException("Request body is required");
        if (!context.callbackVerified())
            throw new FeedbackModerationHttpException(Response.Status.UNAUTHORIZED,
                    "UNVERIFIED_WORKFLOW_CALLBACK", "Workflow callback authentication was not verified");

        var tenant = context.tenantId();
        var principal = context.workflowPrincipal();
        if (tenant == null || principal == null || principal.isBlank() || principal.trim().length() > 200)
            throw new FeedbackModerationHttpException(Response.Status.UNAUTHORIZED,
                    "INVALID_WORKFLOW_IDENTITY", "Verified Workflow identity and tenant are required");

        UUID taskId = parseUuid(request.workflowTaskId(), "workflowTaskId");
        UUID eventId = parseUuid(request.callbackEventId(), "callbackEventId");
        if (request.workflowVersion() < 1)
            throw new BadRequestException("workflowVersion must be positive");
        if (request.status() == null || request.occurredAt() == null)
            throw new BadRequestException("status and occurredAt are required");
        if (request.occurredAt().isAfter(clock.instant().plus(MAX_FUTURE_SKEW)))
            throw new BadRequestException("occurredAt is too far in the future");

        var command = new SynchronizeModerationWorkflowTaskCommand(
                tenant, principal.trim(), taskId, eventId, request.workflowVersion(),
                request.status(), request.occurredAt());
        var result = authorized(() -> outcomes.handle(command));
        return noStore(Response.ok(result)).build();
    }

    private static UUID parseUuid(String value, String field) {
        try { return UUID.fromString(value); }
        catch (RuntimeException invalid) { throw new BadRequestException(field + " must be a UUID"); }
    }

    private static <T> T authorized(java.util.function.Supplier<T> operation) {
        try { return operation.get(); }
        catch (SecurityException denied) {
            throw new FeedbackModerationHttpException(Response.Status.FORBIDDEN,
                    "FORBIDDEN", "Workflow callback principal is not authorized for this tenant");
        } catch (IllegalArgumentException invalid) {
            throw new FeedbackModerationHttpException(Response.Status.BAD_REQUEST,
                    "INVALID_CALLBACK", "Workflow callback payload or task correlation is invalid");
        } catch (IllegalStateException conflict) {
            throw new FeedbackModerationHttpException(Response.Status.CONFLICT,
                    "WORKFLOW_CONFLICT", "Workflow callback conflicts with the persisted task lifecycle");
        }
    }

    private static Response.ResponseBuilder noStore(Response.ResponseBuilder response) {
        return response.header("Cache-Control", "no-store, private")
                .header("Pragma", "no-cache")
                .header("X-Content-Type-Options", "nosniff");
    }

    public record WorkflowCallbackRequest(String workflowTaskId, String callbackEventId,
            long workflowVersion, WorkflowTaskStatus status, Instant occurredAt) { }
}
