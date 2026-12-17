package tech.kayys.numou.feedback.runtime.quarkus;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/** Maps application authorization, validation and optimistic-concurrency failures safely. */
@Provider
public class FeedbackModerationExceptionMapper implements ExceptionMapper<RuntimeException> {
    @Override
    public Response toResponse(RuntimeException failure) {
        if (failure instanceof jakarta.ws.rs.WebApplicationException web) {
            return noStore(Response.fromResponse(web.getResponse())).build();
        }
        if (failure instanceof UnsupportedOperationException) {
            return noStore(Response.status(Response.Status.CONFLICT)
                    .entity(new ErrorResponse("UNSUPPORTED_TARGET", "This moderation target is not supported yet"))).build();
        }
        if (failure instanceof SecurityException) {
            return noStore(Response.status(Response.Status.FORBIDDEN)
                    .entity(new ErrorResponse("FORBIDDEN", "Moderation permission is required"))).build();
        }
        if (failure instanceof IllegalArgumentException) {
            return noStore(Response.status(Response.Status.BAD_REQUEST)
                    .entity(new ErrorResponse("INVALID_REQUEST", "Moderation request is invalid"))).build();
        }
        if (failure instanceof IllegalStateException) {
            return noStore(Response.status(Response.Status.CONFLICT)
                    .entity(new ErrorResponse("CONFLICT", "Moderation state changed; reload and retry"))).build();
        }
        return noStore(Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .entity(new ErrorResponse("INTERNAL_ERROR", "Moderation request failed"))).build();
    }

    private static Response.ResponseBuilder noStore(Response.ResponseBuilder response) {
        return response.header("Cache-Control", "no-store, private")
                .header("Pragma", "no-cache")
                .header("X-Content-Type-Options", "nosniff");
    }

    public record ErrorResponse(String code, String message) { }
}
