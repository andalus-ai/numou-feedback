package tech.kayys.numou.feedback.domain.moderation;
/** Outcome of evaluating a moderation signal against one active policy revision. */
public enum ModerationPolicyDisposition { NO_MATCH, AUTO_HIDE, ESCALATE, MANUAL_REVIEW }
