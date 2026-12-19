package tech.kayys.numou.feedback.runtime.quarkus;

import io.smallrye.common.annotation.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import tech.kayys.numou.feedback.application.command.SaveModerationPolicyCommand;
import tech.kayys.numou.feedback.application.command.SaveModerationPolicyHandler;
import tech.kayys.numou.feedback.application.query.GetModerationPolicyHandler;
import tech.kayys.numou.feedback.application.query.ListModerationPolicyRevisionsHandler;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/** Authenticated moderation-policy administration; tenant and actor are never request fields. */
@Blocking
@ApplicationScoped
@Path("/api/v1/feedback/moderation-policies")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class FeedbackModerationPolicyResource {
    private final SaveModerationPolicyHandler saves;
    private final GetModerationPolicyHandler reads;
    private final ListModerationPolicyRevisionsHandler history;
    private final FeedbackModerationRequestContext context;

    @Inject
    public FeedbackModerationPolicyResource(SaveModerationPolicyHandler saves,
            GetModerationPolicyHandler reads, ListModerationPolicyRevisionsHandler history,
            FeedbackModerationRequestContext context) {
        this.saves = saves; this.reads = reads; this.history = history; this.context = context;
    }

    @POST
    public Response create(PolicyRequest request) {
        validate(request, true);
        UUID id = UUID.randomUUID();
        var result = authorized(() -> {
            var trustedTenant = tenant();
            ModerationPolicy policy = toPolicy(id, 1, request, trustedTenant);
            return saves.handle(new SaveModerationPolicyCommand(trustedTenant, actor(), policy, 0));
        });
        return noStore(Response.status(Response.Status.CREATED).entity(result.policy())).build();
    }

    @PUT
    @Path("/{policyId}")
    public Response update(@PathParam("policyId") String policyId, PolicyRequest request) {
        validate(request, false);
        UUID id = parseId(policyId);
        int expected = request.expectedVersion();
        var result = authorized(() -> {
            var trustedTenant = tenant();
            ModerationPolicy policy = toPolicy(id, expected + 1, request, trustedTenant);
            return saves.handle(new SaveModerationPolicyCommand(trustedTenant, actor(), policy, expected));
        });
        return noStore(Response.ok(result.policy())).build();
    }

    @GET
    @Path("/{policyId}")
    public Response get(@PathParam("policyId") String policyId) {
        UUID id = parseId(policyId);
        var result = authorized(() -> reads.handle(tenant(), actor(), id));
        return noStore(result.<Response.ResponseBuilder>map(Response::ok).orElseGet(() -> Response.status(Response.Status.NOT_FOUND))).build();
    }

    @GET
    @Path("/{policyId}/revisions")
    public Response revisions(@PathParam("policyId") String policyId,
            @QueryParam("limit") Integer requestedLimit, @QueryParam("offset") Integer requestedOffset) {
        UUID id = parseId(policyId);
        int limit = requestedLimit == null ? 25 : requestedLimit;
        int offset = requestedOffset == null ? 0 : requestedOffset;
        var result = authorized(() -> history.handle(tenant(), actor(), id, limit, offset));
        return noStore(Response.ok(result)).build();
    }

    private ModerationPolicy toPolicy(UUID id, int version, PolicyRequest r,
            tech.kayys.numou.foundation.domain.tenant.TenantId trustedTenant) {
        return new ModerationPolicy(id, trustedTenant, r.name(), r.groupId(), r.contentType(), r.targetType(),
                version, r.enabled(), r.autoHideConfidenceBasisPoints(), r.escalationRiskThreshold(),
                r.requiredApprovals(), r.effectiveFrom(), r.effectiveUntil());
    }
    private static void validate(PolicyRequest r, boolean create) {
        if (r == null) throw new BadRequestException("Request body is required");
        if (r.name() == null || r.targetType() == null || r.effectiveFrom() == null
                || r.autoHideConfidenceBasisPoints() == null || r.escalationRiskThreshold() == null
                || r.requiredApprovals() == null || r.enabled() == null)
            throw new BadRequestException("Required policy fields are missing");
        if (create && r.expectedVersion() != null && r.expectedVersion() != 0)
            throw new BadRequestException("Create expectedVersion must be zero");
        if (!create && (r.expectedVersion() == null || r.expectedVersion() < 1))
            throw new BadRequestException("Update expectedVersion must be the current positive version");
    }
    private UUID parseId(String value) {
        try { return UUID.fromString(value); }
        catch (RuntimeException e) { throw new BadRequestException("policyId must be a UUID"); }
    }
    private tech.kayys.numou.foundation.domain.tenant.TenantId tenant() {
        var value = context.tenantId();
        if (value == null) throw new SecurityException("Authenticated tenant context is required");
        return value;
    }
    private String actor() {
        String value = context.moderatorId();
        if (value == null || value.isBlank() || value.trim().length() > 200)
            throw new SecurityException("Authenticated administrator context is required");
        return value.trim();
    }
    private static <T> T authorized(Supplier<T> action) {
        try { return action.get(); }
        catch (SecurityException e) { throw new FeedbackModerationHttpException(Response.Status.FORBIDDEN,
                "FORBIDDEN", "Moderation policy permission is required"); }
        catch (IllegalStateException e) { throw new FeedbackModerationHttpException(Response.Status.CONFLICT,
                "CONFLICT", "Policy revision changed; reload and retry"); }
        catch (IllegalArgumentException e) { throw new FeedbackModerationHttpException(Response.Status.BAD_REQUEST,
                "INVALID_REQUEST", "Moderation policy request is invalid"); }
    }
    private static Response.ResponseBuilder noStore(Response.ResponseBuilder response) {
        return response.header("Cache-Control", "no-store, private")
                .header("Pragma", "no-cache").header("X-Content-Type-Options", "nosniff");
    }
    public record PolicyRequest(String name, String groupId, String contentType,
            ModerationTargetType targetType, Boolean enabled, Integer autoHideConfidenceBasisPoints,
            Integer escalationRiskThreshold, Integer requiredApprovals, Instant effectiveFrom,
            Instant effectiveUntil, Integer expectedVersion) { }
}
