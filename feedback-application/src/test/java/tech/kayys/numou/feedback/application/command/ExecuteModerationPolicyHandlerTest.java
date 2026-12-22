package tech.kayys.numou.feedback.application.command;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.ModerationPolicyExecutionRepository;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ExecuteModerationPolicyHandlerTest {
    private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");

    @Test
    void deniesUntrustedCallerBeforePolicyOrExecutionPersistence() {
        AtomicInteger reads = new AtomicInteger();
        ModerationPolicyRepository policies = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { reads.incrementAndGet(); return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int v) { return p; }
            public List<ModerationPolicy> findApplicable(TenantId t, String g, String ct, ModerationTargetType target, Instant at) {
                reads.incrementAndGet(); return List.of();
            }
        };
        ModerationPolicyExecutionRepository executions = new ModerationPolicyExecutionRepository() {
            public Optional<ModerationPolicyExecutionResult> findResult(TenantId t, String key, String fp) {
                reads.incrementAndGet(); return Optional.empty();
            }
            public ModerationPolicyExecutionResult executeAtomically(ModerationPolicyExecution e, String k, String fp) {
                reads.incrementAndGet(); return null;
            }
        };
        var handler = handler(policies, executions, (t, a, f, type, id) -> false);
        assertThrows(SecurityException.class, () -> handler.handle(command(TenantId.generate())));
        assertEquals(0, reads.get());
    }

    @Test
    void autoHideIsPersistedAsAtomicExecutionWithExactPolicyRevision() {
        TenantId tenant = TenantId.generate();
        ModerationPolicy policy = policy(tenant, 7, 2);
        AtomicReference<ModerationPolicyExecution> captured = new AtomicReference<>();
        ModerationPolicyExecutionRepository executions = new ModerationPolicyExecutionRepository() {
            public Optional<ModerationPolicyExecutionResult> findResult(TenantId t, String key, String fp) {
                return Optional.empty();
            }
            public ModerationPolicyExecutionResult executeAtomically(ModerationPolicyExecution e, String key, String fp) {
                captured.set(e);
                assertEquals(64, fp.length());
                return new ModerationPolicyExecutionResult(e.executionId(), e.evaluation().disposition(), 1, false);
            }
        };
        var result = handler(repository(policy), executions, (t, a, f, type, id) -> true).handle(command(tenant));
        assertEquals(ModerationPolicyDisposition.AUTO_HIDE, result.disposition());
        assertEquals(1, result.resultingResourceVersion());
        assertEquals(7, captured.get().evaluation().policyVersion());
        assertEquals(2, captured.get().requiredApprovals());
        assertEquals("trusted-moderation-service", captured.get().actorId());
    }

    @Test
    void refusesExecutionIfPolicyRevisionChangesAfterEvaluation() {
        TenantId tenant = TenantId.generate();
        ModerationPolicy selected = policy(tenant, 1, 1);
        ModerationPolicy changed = policy(tenant, 2, 1);
        AtomicInteger writes = new AtomicInteger();
        ModerationPolicyRepository policies = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { return Optional.of(changed); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int v) { return p; }
            public List<ModerationPolicy> findApplicable(TenantId t, String g, String ct, ModerationTargetType target, Instant at) {
                return List.of(selected);
            }
        };
        ModerationPolicyExecutionRepository executions = new ModerationPolicyExecutionRepository() {
            public Optional<ModerationPolicyExecutionResult> findResult(TenantId t, String key, String fp) { return Optional.empty(); }
            public ModerationPolicyExecutionResult executeAtomically(ModerationPolicyExecution e, String key, String fp) {
                writes.incrementAndGet(); return null;
            }
        };
        assertThrows(IllegalStateException.class,
                () -> handler(policies, executions, (t, a, f, type, id) -> true).handle(command(tenant)));
        assertEquals(0, writes.get());
    }

    private static ExecuteModerationPolicyHandler handler(ModerationPolicyRepository policies,
            ModerationPolicyExecutionRepository executions,
            tech.kayys.numou.feedback.application.port.ModerationPolicyExecutionAccessPolicy access) {
        return new ExecuteModerationPolicyHandler(new EvaluateModerationPolicyHandler(policies), policies, executions, access);
    }

    private static ModerationPolicyRepository repository(ModerationPolicy policy) {
        return new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { return Optional.of(policy); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int v) { return p; }
            public List<ModerationPolicy> findApplicable(TenantId t, String g, String ct, ModerationTargetType target, Instant at) {
                return List.of(policy);
            }
        };
    }

    private static ExecuteModerationPolicyCommand command(TenantId tenant) {
        FeedbackId feedbackId = FeedbackId.generate();
        return new ExecuteModerationPolicyCommand(tenant, "trusted-moderation-service",
                feedbackId, ModerationTargetType.FEEDBACK, feedbackId.toString(),
                null, null, 20, 9900, 0, "execution-key", NOW);
    }

    private static ModerationPolicy policy(TenantId tenant, int version, int approvals) {
        return new ModerationPolicy(UUID.randomUUID(), tenant, "Auto hide policy", null, null,
                ModerationTargetType.FEEDBACK, version, true, 8500, 95, approvals,
                NOW.minusSeconds(60), null);
    }
}
