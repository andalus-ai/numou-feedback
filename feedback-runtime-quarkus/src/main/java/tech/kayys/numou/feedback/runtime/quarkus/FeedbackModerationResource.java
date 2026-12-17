package tech.kayys.numou.feedback.runtime.quarkus;

import io.smallrye.common.annotation.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionCommand;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionHandler;
import tech.kayys.numou.feedback.application.query.ListModerationHistoryHandler;
import tech.kayys.numou.feedback.application.query.ListModerationHistoryQuery;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.ModerationAction;
import tech.kayys.numou.feedback.domain.moderation.ModerationReasonCode;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;

import java.time.Clock;
import java.util.function.Supplier;

/** Authenticated moderation command and audit-history endpoints. */
@Blocking
@ApplicationScoped
@Path("/api/v1/feedback/{feedbackId}/moderation-decisions")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class FeedbackModerationResource {
    private final RecordModerationDecisionHandler decisions;
    private final ListModerationHistoryHandler history;
    private final FeedbackModerationRequestContext requestContext;
    private final Clock clock;

    @Inject
    public FeedbackModerationResource(RecordModerationDecisionHandler decisions,
                                      ListModerationHistoryHandler history,
                                      FeedbackModerationRequestContext requestContext,
                                      Clock clock) {
        this.decisions = decisions;
        this.history = history;
        this.requestContext = requestContext;
        this.clock = clock;
    }

    @POST
    public Response record(@PathParam("feedbackId") String feedbackId,
                           @HeaderParam("Idempotency-Key") String idempotencyKey,
                           ModerationDecisionRequest request) {
        if (request == null) throw new jakarta.ws.rs.BadRequestException("Request body is required");
        if (request.targetType() == null || request.action() == null || request.reasonCode() == null
                || request.expectedResourceVersion() == null) {
            throw new jakarta.ws.rs.BadRequestException("targetType, action, reasonCode and expectedResourceVersion are required");
        }
        if (request.targetId() == null || request.targetId().isBlank() || request.targetId().length() > 200) {
            throw new jakarta.ws.rs.BadRequestException("targetId must contain 1..200 characters");
        }
        if (request.expectedResourceVersion() < 0) {
            throw new jakarta.ws.rs.BadRequestException("expectedResourceVersion cannot be negative");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new jakarta.ws.rs.BadRequestException("Idempotency-Key header is required");
        }
        var result = authorized(() -> decisions.handle(new RecordModerationDecisionCommand(
                trustedTenantId(), trustedModeratorId(),
                FeedbackId.of(java.util.UUID.fromString(feedbackId)),
                request.targetType(), request.targetId(), request.action(), request.reasonCode(),
                request.expectedResourceVersion(), idempotencyKey, clock.instant())));
        return noStore(Response.status(result.replayed()
                ? Response.Status.OK : Response.Status.CREATED).entity(result)).build();
    }

    @GET
    public Response list(@PathParam("feedbackId") String feedbackId,
                         @QueryParam("limit") Integer requestedLimit,
                         @QueryParam("offset") Integer requestedOffset) {
        int limit = requestedLimit == null ? 25 : requestedLimit;
        int offset = requestedOffset == null ? 0 : requestedOffset;
        var result = authorized(() -> history.handle(new ListModerationHistoryQuery(
                trustedTenantId(), trustedModeratorId(),
                FeedbackId.of(java.util.UUID.fromString(feedbackId)), limit, offset)));
        return noStore(Response.ok(result)).build();
    }

    private static <T> T authorized(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (SecurityException denied) {
            throw new FeedbackModerationHttpException(Response.Status.FORBIDDEN,
                    "FORBIDDEN", "Moderation permission is required");
        } catch (UnsupportedOperationException unsupported) {
            throw new FeedbackModerationHttpException(Response.Status.CONFLICT,
                    "UNSUPPORTED_TARGET", "This moderation target is not supported yet");
        } catch (IllegalStateException conflict) {
            throw new FeedbackModerationHttpException(Response.Status.CONFLICT,
                    "CONFLICT", "Moderation state changed; reload and retry");
        } catch (IllegalArgumentException invalid) {
            throw new FeedbackModerationHttpException(Response.Status.BAD_REQUEST,
                    "INVALID_REQUEST", "Moderation request is invalid");
        }
    }

    private tech.kayys.numou.foundation.domain.tenant.TenantId trustedTenantId() {
        var tenant = requestContext.tenantId();
        if (tenant == null) throw new SecurityException("Authenticated tenant context is required");
        return tenant;
    }

    private String trustedModeratorId() {
        String moderator = requestContext.moderatorId();
        if (moderator == null || moderator.isBlank() || moderator.trim().length() > 200) {
            throw new SecurityException("Authenticated moderator context is required");
        }
        return moderator.trim();
    }

    private static Response.ResponseBuilder noStore(Response.ResponseBuilder response) {
        return response.header("Cache-Control", "no-store, private")
                .header("Pragma", "no-cache")
                .header("X-Content-Type-Options", "nosniff");
    }

    public record ModerationDecisionRequest(ModerationTargetType targetType, String targetId,
                                            ModerationAction action, ModerationReasonCode reasonCode,
                                            Long expectedResourceVersion) { }
}
