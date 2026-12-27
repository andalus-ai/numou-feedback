package tech.kayys.numou.feedback.runtime.quarkus;

import io.quarkus.security.Authenticated;
import io.smallrye.common.annotation.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import tech.kayys.numou.feedback.application.command.RecordModerationWorkflowApprovalCommand;
import tech.kayys.numou.feedback.application.command.RecordModerationWorkflowApprovalHandler;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalRepository;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowApprovalVote;

import java.time.Clock;
import java.util.UUID;

/** Authenticated human vote and separately authorized approval-audit endpoints. */
@Authenticated
@Blocking
@ApplicationScoped
@Path("/api/v1/feedback/workflow-tasks/{workflowTaskId}/approvals")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class FeedbackModerationWorkflowApprovalResource {
    private final RecordModerationWorkflowApprovalHandler record;
    private final ModerationWorkflowApprovalRepository approvals;
    private final FeedbackModerationRequestContext context;
    private final ModerationWorkflowApprovalHistoryAccessPolicy historyAccess;
    private final Clock clock;

    @Inject
    public FeedbackModerationWorkflowApprovalResource(
            RecordModerationWorkflowApprovalHandler record,
            ModerationWorkflowApprovalRepository approvals,
            FeedbackModerationRequestContext context,
            ModerationWorkflowApprovalHistoryAccessPolicy historyAccess,
            Clock clock) {
        this.record = record;
        this.approvals = approvals;
        this.context = context;
        this.historyAccess = historyAccess;
        this.clock = clock;
    }

    @POST
    public Response vote(@PathParam("workflowTaskId") String taskId,
                         @HeaderParam("Idempotency-Key") String idempotencyKey,
                         ApprovalVoteRequest request) {
        UUID workflowTask = parseTaskId(taskId);
        if (request == null || request.vote() == null)
            throw new BadRequestException("vote is required");
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.trim().length() > 200)
            throw new BadRequestException("Idempotency-Key header must contain 1..200 characters");

        var result = authorized(() -> record.handle(new RecordModerationWorkflowApprovalCommand(
                trustedTenant(), trustedActor(), workflowTask, request.vote(),
                idempotencyKey, clock.instant())));
        return noStore(Response.status(result.replayed()
                ? Response.Status.OK : Response.Status.CREATED).entity(result)).build();
    }

    @GET
    public Response history(@PathParam("workflowTaskId") String taskId,
                            @QueryParam("limit") Integer requestedLimit,
                            @QueryParam("offset") Integer requestedOffset) {
        UUID workflowTask = parseTaskId(taskId);
        int limit = requestedLimit == null ? 25 : requestedLimit;
        int offset = requestedOffset == null ? 0 : requestedOffset;
        if (limit < 1 || limit > 100 || offset < 0 || offset > 100_000)
            throw new BadRequestException("limit must be 1..100 and offset must be 0..100000");

        var page = authorized(() -> {
            var tenant = trustedTenant();
            var actor = trustedActor();
            // History permission is deliberately distinct from permission to cast a vote.
            if (!historyAccess.mayRead(tenant, actor, workflowTask))
                throw new SecurityException("Approval history access denied");
            var summary = approvals.findSummary(tenant, workflowTask)
                    .orElseThrow(() -> new NotFoundException("Workflow approval task was not found"));
            var entries = approvals.findHistory(tenant, workflowTask, limit, offset);
            return new ApprovalHistoryResponse(summary, entries, limit, offset);
        });
        return noStore(Response.ok(page)).build();
    }

    private TenantAndActor unused() { return null; }

    private tech.kayys.numou.foundation.domain.tenant.TenantId trustedTenant() {
        var tenant = context.tenantId();
        if (tenant == null) throw new SecurityException("Authenticated tenant context is required");
        return tenant;
    }

    private FeedbackActor trustedActor() {
        String id = context.moderatorId();
        String type = context.moderatorActorType();
        if (id == null || id.isBlank() || id.trim().length() > 200)
            throw new SecurityException("Authenticated human principal is required");
        return new FeedbackActor(type, id);
    }

    private static UUID parseTaskId(String value) {
        try { return UUID.fromString(value); }
        catch (RuntimeException e) { throw new BadRequestException("workflowTaskId must be a UUID"); }
    }

    private static <T> T authorized(java.util.function.Supplier<T> operation) {
        try { return operation.get(); }
        catch (SecurityException denied) {
            throw new FeedbackModerationHttpException(Response.Status.FORBIDDEN,
                    "FORBIDDEN", "Moderation Workflow approval permission is required");
        } catch (IllegalArgumentException invalid) {
            throw new FeedbackModerationHttpException(Response.Status.BAD_REQUEST,
                    "INVALID_REQUEST", "Moderation Workflow approval request is invalid");
        } catch (IllegalStateException conflict) {
            throw new FeedbackModerationHttpException(Response.Status.CONFLICT,
                    "CONFLICT", "Workflow task or approval state changed; reload and retry");
        }
    }

    private static Response.ResponseBuilder noStore(Response.ResponseBuilder response) {
        return response.header("Cache-Control", "no-store, private")
                .header("Pragma", "no-cache")
                .header("X-Content-Type-Options", "nosniff");
    }

    public record ApprovalVoteRequest(ModerationWorkflowApprovalVote vote) { }
    public record ApprovalHistoryResponse(
            tech.kayys.numou.feedback.application.command.ModerationWorkflowApprovalSummary summary,
            java.util.List<tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowApproval> approvals,
            int limit, int offset) { }
    private record TenantAndActor() { }
}
