package tech.kayys.numou.feedback.application.query;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionResult;
import tech.kayys.numou.feedback.application.port.ModerationDecisionRepository;
import tech.kayys.numou.feedback.application.port.ModerationHistoryAccessPolicy;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ListModerationHistoryHandlerTest {
    @Test
    void authorizesBeforeReadingAndReturnsBoundedPage() {
        TenantId tenant = TenantId.generate();
        FeedbackId feedback = FeedbackId.generate();
        FakeRepository repository = new FakeRepository();
        repository.rows.add(decision(tenant, feedback, "moderator-1"));
        repository.rows.add(decision(tenant, feedback, "moderator-2"));
        AtomicInteger policyCalls = new AtomicInteger();
        ModerationHistoryAccessPolicy policy = (t, actor, id) -> {
            policyCalls.incrementAndGet();
            return tenant.equals(t) && "auditor".equals(actor) && feedback.equals(id);
        };
        var handler = new ListModerationHistoryHandler(repository, policy);

        var page = handler.handle(new ListModerationHistoryQuery(tenant, "auditor", feedback, 1, 0));

        assertEquals(1, page.decisions().size());
        assertTrue(page.hasMore());
        assertEquals(1, page.nextOffset());
        assertEquals(1, policyCalls.get());
        assertEquals(1, repository.calls.get());
    }

    @Test
    void deniesHistoryBeforeRepositoryAccess() {
        FakeRepository repository = new FakeRepository();
        var handler = new ListModerationHistoryHandler(repository, (t, actor, id) -> false);
        assertThrows(SecurityException.class, () -> handler.handle(
                new ListModerationHistoryQuery(TenantId.generate(), "intruder",
                        FeedbackId.generate(), 25, 0)));
        assertEquals(0, repository.calls.get());
    }

    @Test
    void rejectsUnboundedPagination() {
        FakeRepository repository = new FakeRepository();
        var handler = new ListModerationHistoryHandler(repository, (t, actor, id) -> true);
        assertThrows(IllegalArgumentException.class, () -> handler.handle(
                new ListModerationHistoryQuery(TenantId.generate(), "auditor",
                        FeedbackId.generate(), 101, 0)));
        assertEquals(0, repository.calls.get());
    }

    private static ModerationDecision decision(TenantId tenant, FeedbackId feedback, String actor) {
        return ModerationDecision.record(tenant, feedback, ModerationTargetType.FEEDBACK,
                feedback.toString(), ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM,
                new FeedbackActor("staff", actor), Instant.parse("2026-12-17T00:00:00Z"), 0);
    }

    private static final class FakeRepository implements ModerationDecisionRepository {
        private final AtomicInteger calls = new AtomicInteger();
        private final List<ModerationDecision> rows = new ArrayList<>();
        @Override public Optional<RecordModerationDecisionResult> findResult(TenantId t, String key, String hash) {
            return Optional.empty();
        }
        @Override public RecordModerationDecisionResult recordAtomically(ModerationDecision d, String key, String hash) {
            throw new UnsupportedOperationException();
        }
        @Override public List<ModerationDecision> findHistory(TenantId tenant, FeedbackId feedback, int limit, int offset) {
            calls.incrementAndGet();
            return rows.stream().skip(offset).limit(limit).toList();
        }
    }
}
