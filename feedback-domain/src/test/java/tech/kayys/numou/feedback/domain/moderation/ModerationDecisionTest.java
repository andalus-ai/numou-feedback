package tech.kayys.numou.feedback.domain.moderation;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ModerationDecisionTest {
    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final FeedbackId feedbackId = FeedbackId.generate();
    private final FeedbackActor moderator = new FeedbackActor("staff", "moderator-1");
    private final Instant now = Instant.parse("2026-12-16T06:00:00Z");

    @Test
    void recordsTenantScopedDecisionWithoutFreeFormContent() {
        ModerationDecision decision = ModerationDecision.record(
                tenantId, feedbackId, ModerationTargetType.FEEDBACK, feedbackId.toString(),
                ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM, moderator, now, 3);

        assertEquals(tenantId, decision.tenantId());
        assertEquals(feedbackId, decision.feedbackId());
        assertEquals(ModerationAction.HIDE_CONTENT, decision.action());
        assertEquals(ModerationReasonCode.SPAM, decision.reasonCode());
        assertEquals(3, decision.expectedResourceVersion());
        assertNotNull(decision.decisionId());
    }

    @Test
    void requiresFeedbackTargetToMatchParentFeedback() {
        assertThrows(IllegalArgumentException.class, () -> ModerationDecision.record(
                tenantId, feedbackId, ModerationTargetType.FEEDBACK, UUID.randomUUID().toString(),
                ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM, moderator, now, 0));
    }

    @Test
    void restoreRequiresFalsePositiveReason() {
        assertThrows(IllegalArgumentException.class, () -> ModerationDecision.record(
                tenantId, feedbackId, ModerationTargetType.FEEDBACK, feedbackId.toString(),
                ModerationAction.RESTORE_CONTENT, ModerationReasonCode.SPAM, moderator, now, 0));
    }

    @Test
    void rejectsNegativeExpectedVersion() {
        assertThrows(IllegalArgumentException.class, () -> ModerationDecision.record(
                tenantId, feedbackId, ModerationTargetType.FEEDBACK, feedbackId.toString(),
                ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM, moderator, now, -1));
    }
}
