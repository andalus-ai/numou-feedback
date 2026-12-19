package tech.kayys.numou.feedback.domain.moderation;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
/** Versioned tenant-owned policy; optional group/content type narrow its scope. */
public record ModerationPolicy(UUID policyId, TenantId tenantId, String name, String groupId,
        String contentType, ModerationTargetType targetType, int version, boolean enabled,
        int autoHideConfidenceBasisPoints, int escalationRiskThreshold, int requiredApprovals,
        Instant effectiveFrom, Instant effectiveUntil) {
    public ModerationPolicy {
        Objects.requireNonNull(policyId, "policyId cannot be null");
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        name = required(name, "name", 120);
        groupId = optional(groupId, 200);
        contentType = optional(contentType, 100);
        Objects.requireNonNull(targetType, "targetType cannot be null");
        if (version < 1) throw new IllegalArgumentException("version must be positive");
        if (autoHideConfidenceBasisPoints < 0 || autoHideConfidenceBasisPoints > 10000)
            throw new IllegalArgumentException("autoHideConfidenceBasisPoints must be 0..10000");
        if (escalationRiskThreshold < 0 || escalationRiskThreshold > 100)
            throw new IllegalArgumentException("escalationRiskThreshold must be 0..100");
        if (requiredApprovals < 1 || requiredApprovals > 5)
            throw new IllegalArgumentException("requiredApprovals must be 1..5");
        Objects.requireNonNull(effectiveFrom, "effectiveFrom cannot be null");
        if (effectiveUntil != null && !effectiveUntil.isAfter(effectiveFrom))
            throw new IllegalArgumentException("effectiveUntil must be after effectiveFrom");
    }
    public boolean matches(String candidateGroupId, String candidateContentType,
            ModerationTargetType candidateTargetType, Instant at) {
        Objects.requireNonNull(at, "at cannot be null");
        return enabled && !at.isBefore(effectiveFrom) && (effectiveUntil == null || at.isBefore(effectiveUntil))
                && targetType == candidateTargetType
                && (groupId == null || groupId.equals(candidateGroupId))
                && (contentType == null || contentType.equalsIgnoreCase(candidateContentType));
    }
    public ModerationPolicyEvaluation evaluate(String candidateGroupId, String candidateContentType,
            ModerationTargetType candidateTargetType, int riskScore, int confidenceBasisPoints, Instant at) {
        if (riskScore < 0 || riskScore > 100 || confidenceBasisPoints < 0 || confidenceBasisPoints > 10000)
            throw new IllegalArgumentException("moderation scores are outside their supported ranges");
        ModerationPolicyDisposition outcome = !matches(candidateGroupId, candidateContentType, candidateTargetType, at)
                ? ModerationPolicyDisposition.NO_MATCH
                : riskScore >= escalationRiskThreshold ? ModerationPolicyDisposition.ESCALATE
                : confidenceBasisPoints >= autoHideConfidenceBasisPoints ? ModerationPolicyDisposition.AUTO_HIDE
                : ModerationPolicyDisposition.MANUAL_REVIEW;
        return new ModerationPolicyEvaluation(policyId, version, outcome, riskScore, confidenceBasisPoints);
    }
    private static String required(String v, String field, int max) {
        String s = Objects.requireNonNull(v, field + " cannot be null").trim();
        if (s.isEmpty() || s.length() > max) throw new IllegalArgumentException(field + " length is invalid");
        return s;
    }
    private static String optional(String v, int max) {
        if (v == null || v.isBlank()) return null;
        String s = v.trim();
        if (s.length() > max) throw new IllegalArgumentException("scope value is too long");
        return s;
    }
}
