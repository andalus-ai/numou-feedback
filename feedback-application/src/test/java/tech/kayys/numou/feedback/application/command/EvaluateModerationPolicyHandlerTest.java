package tech.kayys.numou.feedback.application.command;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class EvaluateModerationPolicyHandlerTest {
    private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");

    @Test
    void choosesMostSpecificPolicyAndEvaluatesAgainstItsCurrentRevision() {
        TenantId tenant = TenantId.generate();
        ModerationPolicy broad = policy(tenant, UUID.randomUUID(), null, null, 1);
        ModerationPolicy exact = policy(tenant, UUID.randomUUID(), "community", "comment", 4);
        ModerationPolicyRepository repository = repository(List.of(broad, exact));
        var handler = new EvaluateModerationPolicyHandler(repository);

        var result = handler.handle(command(tenant, "community", "comment", 20, 9500));
        assertTrue(result.evaluation().isPresent());
        assertEquals(exact.policyId(), result.evaluation().orElseThrow().policyId());
        assertEquals(4, result.evaluation().orElseThrow().policyVersion());
        assertEquals(ModerationPolicyDisposition.AUTO_HIDE,
                result.evaluation().orElseThrow().disposition());
    }

    @Test
    void returnsEmptyWhenNoPolicyMatches() {
        TenantId tenant = TenantId.generate();
        var handler = new EvaluateModerationPolicyHandler(repository(List.of(
                policy(tenant, UUID.randomUUID(), "different-group", "comment", 1))));
        assertTrue(handler.handle(command(tenant, "community", "comment", 10, 9900))
                .evaluation().isEmpty());
    }

    @Test
    void failsClosedWhenPoliciesHaveEqualSpecificity() {
        TenantId tenant = TenantId.generate();
        var handler = new EvaluateModerationPolicyHandler(repository(List.of(
                policy(tenant, UUID.randomUUID(), "community", null, 1),
                policy(tenant, UUID.randomUUID(), null, "comment", 1))));
        assertThrows(IllegalStateException.class,
                () -> handler.handle(command(tenant, "community", "comment", 10, 9900)));
    }

    @Test
    void validatesClassifierScoresBeforeRepositoryAccess() {
        AtomicInteger reads = new AtomicInteger();
        ModerationPolicyRepository repository = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int v) { return p; }
            public List<ModerationPolicy> findApplicable(TenantId t, String g, String c,
                    ModerationTargetType target, Instant at) { reads.incrementAndGet(); return List.of(); }
        };
        var handler = new EvaluateModerationPolicyHandler(repository);
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(command(TenantId.generate(), "community", "comment", 101, 10000)));
        assertEquals(0, reads.get());
    }

    private static ModerationPolicyRepository repository(List<ModerationPolicy> policies) {
        return new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int v) { return p; }
            public List<ModerationPolicy> findApplicable(TenantId t, String g, String c,
                    ModerationTargetType target, Instant at) {
                return policies.stream().filter(p -> p.tenantId().equals(t)).toList();
            }
        };
    }

    private static EvaluateModerationPolicyCommand command(TenantId tenant, String group,
            String contentType, int risk, int confidence) {
        return new EvaluateModerationPolicyCommand(tenant, group, contentType,
                ModerationTargetType.COMMENT, risk, confidence, NOW);
    }

    private static ModerationPolicy policy(TenantId tenant, UUID id, String group,
            String contentType, int version) {
        return new ModerationPolicy(id, tenant, "Policy " + version, group, contentType,
                ModerationTargetType.COMMENT, version, true, 9000, 90, 2,
                NOW.minusSeconds(60), NOW.plusSeconds(3600));
    }
}
