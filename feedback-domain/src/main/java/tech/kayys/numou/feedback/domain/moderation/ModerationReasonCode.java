package tech.kayys.numou.feedback.domain.moderation;

/** Stable, non-PII reason taxonomy suitable for audit events and analytics. */
public enum ModerationReasonCode {
    SPAM,
    ABUSIVE_CONTENT,
    HARASSMENT,
    PERSONAL_DATA_EXPOSURE,
    ILLEGAL_CONTENT,
    OFF_TOPIC,
    DUPLICATE_CONTENT,
    FALSE_POSITIVE,
    OTHER_POLICY_VIOLATION
}
