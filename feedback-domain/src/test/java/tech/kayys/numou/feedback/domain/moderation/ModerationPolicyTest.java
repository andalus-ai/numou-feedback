package tech.kayys.numou.feedback.domain.moderation;
import org.junit.jupiter.api.Test;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
class ModerationPolicyTest {
    private static final Instant NOW = Instant.parse("2026-12-19T00:00:00Z");
    private ModerationPolicy policy() {
        return new ModerationPolicy(UUID.randomUUID(), TenantId.generate(), "Default",
                "community", "comment", ModerationTargetType.COMMENT, 2, true,
                8500, 90, 2, NOW.minusSeconds(60), NOW.plusSeconds(3600));
    }
    @Test void escalatesBeforeAutomaticHideWhenRiskThresholdIsReached() {
        var result = policy().evaluate("community", "comment", ModerationTargetType.COMMENT, 90, 9900, NOW);
        assertEquals(ModerationPolicyDisposition.ESCALATE, result.disposition());
        assertEquals(2, result.policyVersion());
    }
    @Test void autoHidesOnlyWhenConfidenceThresholdIsReachedBelowEscalationRisk() {
        var result = policy().evaluate("community", "comment", ModerationTargetType.COMMENT, 20, 8500, NOW);
        assertEquals(ModerationPolicyDisposition.AUTO_HIDE, result.disposition());
    }
    @Test void doesNotMatchWrongGroupOrExpiredPolicy() {
        var p = policy();
        assertEquals(ModerationPolicyDisposition.NO_MATCH,
                p.evaluate("other", "comment", ModerationTargetType.COMMENT, 10, 9900, NOW).disposition());
        assertEquals(ModerationPolicyDisposition.NO_MATCH,
                p.evaluate("community", "comment", ModerationTargetType.COMMENT, 10, 9900, NOW.plusSeconds(4000)).disposition());
    }
    @Test void rejectsInvalidThresholds() {
        assertThrows(IllegalArgumentException.class, () -> new ModerationPolicy(UUID.randomUUID(),
                TenantId.generate(), "bad", null, null, ModerationTargetType.FEEDBACK, 1, true,
                10001, 80, 1, NOW, null));
    }
}
