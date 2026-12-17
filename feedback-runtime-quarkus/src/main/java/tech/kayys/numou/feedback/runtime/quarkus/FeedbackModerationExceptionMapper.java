package tech.kayys.numou.feedback.runtime.quarkus;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/** Maps only moderation-specific failures; other Feedback endpoints keep their own mappings. */
@Provider
public class FeedbackModerationExceptionMapper implements ExceptionMapper<FeedbackModerationHttpException> {
    @Override
    public Response toResponse(FeedbackModerationHttpException failure) {
        return Response.status(failure.status())
                .entity(new ErrorResponse(failure.code(), failure.getMessage()))
                .header("Cache-Control", "no-store, private")
                .header("Pragma", "no-cache")
                .header("X-Content-Type-Options", "nosniff")
                .build();
    }

    public record ErrorResponse(String code, String message) { }
}
