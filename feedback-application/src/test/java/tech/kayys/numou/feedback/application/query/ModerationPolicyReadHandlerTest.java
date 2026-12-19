package tech.kayys.numou.feedback.application.query;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.port.ModerationPolicyHistoryAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ModerationPolicyReadHandlerTest {
    @Test
    void policyReadAuthorizesBeforeRepositoryAccess() {
        TenantId tenant = TenantId.generate();
        AtomicInteger reads = new AtomicInteger();
        ModerationPolicyRepository repository = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { reads.incrementAndGet(); return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int v) { return p; }
        };
        var handler = new GetModerationPolicyHandler(repository, (t, actor, id) -> false);
        assertThrows(SecurityException.class, () -> handler.handle(tenant, "operator", UUID.randomUUID()));
        assertEquals(0, reads.get());
    }

    @Test
    void historyRequiresSeparateReadAuthorizationAndBoundsPagination() {
        TenantId tenant = TenantId.generate();
        AtomicInteger reads = new AtomicInteger();
        ModerationPolicyRepository repository = new ModerationPolicyRepository() {
            public Optional<ModerationPolicy> find(TenantId t, UUID id) { return Optional.empty(); }
            public ModerationPolicy saveNextVersion(ModerationPolicy p, int v) { return p; }
            public List<ModerationPolicy> findHistory(TenantId t, UUID id, int limit, int offset) {
                reads.incrementAndGet(); return List.of();
            }
        };
        var denied = new ListModerationPolicyRevisionsHandler(repository, (t, actor, id) -> false);
        UUID id = UUID.randomUUID();
        assertThrows(SecurityException.class, () -> denied.handle(tenant, "operator", id, 10, 0));
        assertEquals(0, reads.get());
        var allowed = new ListModerationPolicyRevisionsHandler(repository, (t, actor, policyId) -> true);
        assertThrows(IllegalArgumentException.class, () -> allowed.handle(tenant, "operator", id, 101, 0));
        assertEquals(0, reads.get());
        assertTrue(allowed.handle(tenant, "operator", id, 10, 0).revisions().isEmpty());
        assertEquals(1, reads.get());
    }
}
