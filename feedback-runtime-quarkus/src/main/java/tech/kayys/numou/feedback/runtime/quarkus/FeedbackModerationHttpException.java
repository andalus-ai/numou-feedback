package tech.kayys.numou.feedback.runtime.quarkus;

import jakarta.ws.rs.core.Response;

/** Transport-scoped failure; avoids changing exception mapping for unrelated Feedback APIs. */
public final class FeedbackModerationHttpException extends RuntimeException {
    private final Response.Status status;
    private final String code;

    public FeedbackModerationHttpException(Response.Status status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public Response.Status status() { return status; }
    public String code() { return code; }
}
