package tech.kayys.numou.feedback.domain.moderation;

/** Content moderation operations; workflow status changes remain owned by Feedback. */
public enum ModerationAction {
    HIDE_CONTENT,
    RESTORE_CONTENT,
    MARK_AS_SPAM,
    CLEAR_SPAM_FLAG
}
