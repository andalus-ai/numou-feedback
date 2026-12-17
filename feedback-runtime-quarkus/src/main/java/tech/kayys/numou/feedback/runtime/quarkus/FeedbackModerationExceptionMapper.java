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
            return web.getResponse();
        }
        if (failure instanceof UnsupportedOperationException) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(new ErrorResponse("UNSUPPORTED_TARGET", "This moderation target is not supported yet")).build();
        }
        if (failure instanceof SecurityException) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity(new ErrorResponse("FORBIDDEN", "Moderation permission is required")).build();
        }
        if (failure instanceof IllegalArgumentException) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(new ErrorResponse("INVALID_REQUEST", "Moderation request is invalid")).build();
        }
        if (failure instanceof IllegalStateException) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(new ErrorResponse("CONFLICT", "Moderation state changed; reload and retry")).build();
        }
        return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .entity(new ErrorResponse("INTERNAL_ERROR", "Moderation request failed")).build();
    }

    public record ErrorResponse(String code, String message) { }
}
