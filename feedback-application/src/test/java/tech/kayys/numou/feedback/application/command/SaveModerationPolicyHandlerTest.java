package tech.kayys.numou.feedback.application.command;
import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
class SaveModerationPolicyHandlerTest {
    @Test void authorizesBeforeReadingAndSavesNextRevision() {
        TenantId tenant = TenantId.generate();
        ModerationPolicy policy = policy(tenant, 1);
        AtomicInteger reads = new AtomicInteger();
        ModerationPolicyRepository repository = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { reads.incrementAndGet(); return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int expected) { return p; }
        };
        var handler = new SaveModerationPolicyHandler(repository, (t, actor, p) -> true);
        assertEquals(policy, handler.handle(new SaveModerationPolicyCommand(tenant, "admin", policy, 0)).policy());
        assertEquals(1, reads.get());
    }
    @Test void rejectsCrossTenantPolicyBeforeRepositoryAccess() {
        AtomicInteger reads = new AtomicInteger();
        ModerationPolicyRepository repository = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { reads.incrementAndGet(); return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int expected) { return p; }
        };
        var handler = new SaveModerationPolicyHandler(repository, (t, actor, p) -> true);
        assertThrows(SecurityException.class, () -> handler.handle(new SaveModerationPolicyCommand(
                TenantId.generate(), "admin", policy(TenantId.generate(), 1), 0)));
        assertEquals(0, reads.get());
    }
    @Test void deniesUnauthorizedActorBeforeRepositoryAccess() {
        AtomicInteger reads = new AtomicInteger();
        ModerationPolicyRepository repository = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { reads.incrementAndGet(); return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int expected) { return p; }
        };
        var handler = new SaveModerationPolicyHandler(repository, (t, actor, p) -> false);
        TenantId tenant = TenantId.generate();
        assertThrows(SecurityException.class, () -> handler.handle(new SaveModerationPolicyCommand(
                tenant, "intruder", policy(tenant, 1), 0)));
        assertEquals(0, reads.get());
    }
    private static ModerationPolicy policy(TenantId tenant, int version) {
        return new ModerationPolicy(UUID.randomUUID(), tenant, "Default", null, null,
                ModerationTargetType.FEEDBACK, version, true, 9000, 95, 2,
                Instant.parse("2026-12-19T00:00:00Z"), null);
    }
}
