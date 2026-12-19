package tech.kayys.numou.feedback.adapter.postgres;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionResult;
import tech.kayys.numou.feedback.domain.*;
import tech.kayys.numou.feedback.domain.comment.*;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.Comparator;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class PostgresModerationDecisionRepositoryTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static DataSource dataSource;

    @BeforeAll
    static void migrate() throws Exception {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setURL(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        dataSource = ds;
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("DROP SCHEMA public CASCADE");
            s.execute("CREATE SCHEMA public");
        }
        Path directory = Path.of("src/main/resources/db/migration");
        try (var migrations = Files.list(directory)) {
            for (Path migration : migrations
                    .filter(p -> p.getFileName().toString().matches("V[0-9]+__.*\\.sql"))
                    .sorted(Comparator.comparingInt(PostgresModerationDecisionRepositoryTest::version))
                    .toList()) {
                try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                    for (String statement : Files.readString(migration).split(";")) {
                        if (!statement.isBlank()) s.execute(statement);
                    }
                }
            }
        }
    }

    @Test
    void feedbackModerationIsTenantScopedAtomicAndIdempotent() throws Exception {
        TenantId tenant = TenantId.generate();
        Feedback feedback = createFeedback(tenant, "moderation-feedback");
        PostgresModerationDecisionRepository repository = new PostgresModerationDecisionRepository(dataSource);
        ModerationDecision decision = decision(tenant, feedback.id(), ModerationTargetType.FEEDBACK,
                feedback.id().toString(), 0, ModerationAction.HIDE_CONTENT, "moderation-key-a");

        RecordModerationDecisionResult first = repository.recordAtomically(decision,
                "moderation-key-a", "a".repeat(64));
        RecordModerationDecisionResult retry = repository.findResult(tenant,
                "moderation-key-a", "a".repeat(64)).orElseThrow().asReplay();

        assertFalse(first.replayed());
        assertTrue(retry.replayed());
        assertEquals(decision.decisionId(), retry.decision().decisionId());
        try (Connection c = dataSource.getConnection();
             var s = c.prepareStatement("""
                     SELECT moderation_hidden, moderation_spam_flagged, moderation_version
                       FROM feedback_items WHERE tenant_id = ? AND id = ?
                     """)) {
            s.setObject(1, tenant.value());
            s.setObject(2, feedback.id().value());
            try (var row = s.executeQuery()) {
                assertTrue(row.next());
                assertTrue(row.getBoolean(1));
                assertFalse(row.getBoolean(2));
                assertEquals(1, row.getLong(3));
            }
        }
        assertEquals(1, count("feedback_moderation_decisions", tenant));
        assertEquals(2, count("feedback_outbox", tenant));

        // Append-only database rules suppress mutation attempts.
        try (Connection c = dataSource.getConnection();
             var update = c.prepareStatement("UPDATE feedback_moderation_decisions SET reason_code = 'OTHER_POLICY_VIOLATION' WHERE tenant_id = ?")) {
            update.setObject(1, tenant.value());
            assertEquals(0, update.executeUpdate());
        }
        assertEquals(1, count("feedback_moderation_decisions", tenant));
    }

    @Test
    void commentTargetMustBelongToTenantAndParentFeedback() {
        TenantId tenant = TenantId.generate();
        Feedback first = createFeedback(tenant, "moderation-parent-one");
        Feedback second = createFeedback(tenant, "moderation-parent-two");
        FeedbackComment comment = FeedbackComment.add(FeedbackCommentId.generate(), tenant, first.id(),
                null, new FeedbackActor("user", "comment-author"),
                FeedbackCommentVisibility.PUBLIC, "comment body", Instant.parse("2026-12-16T10:00:00Z"));
        new PostgresFeedbackCommentRepository(dataSource).save(comment, "moderation-comment");
        PostgresModerationDecisionRepository repository = new PostgresModerationDecisionRepository(dataSource);

        ModerationDecision wrongParent = decision(tenant, second.id(), ModerationTargetType.COMMENT,
                comment.id().toString(), 0, ModerationAction.HIDE_CONTENT, "wrong-parent");
        assertThrows(IllegalArgumentException.class,
                () -> repository.recordAtomically(wrongParent, "wrong-parent", "b".repeat(64)));

        ModerationDecision correct = decision(tenant, first.id(), ModerationTargetType.COMMENT,
                comment.id().toString(), 0, ModerationAction.MARK_AS_SPAM, "comment-spam");
        repository.recordAtomically(correct, "comment-spam", "c".repeat(64));
        try (Connection c = dataSource.getConnection();
             var s = c.prepareStatement("SELECT moderation_spam_flagged, moderation_version FROM feedback_comments WHERE tenant_id = ? AND id = ?")) {
            s.setObject(1, tenant.value());
            s.setObject(2, comment.id().value());
            try (var row = s.executeQuery()) {
                assertTrue(row.next());
                assertTrue(row.getBoolean(1));
                assertEquals(1, row.getLong(2));
            }
        }
    }

    @Test
    void staleVersionAndOutboxFailureRollbackAllWrites() throws Exception {
        TenantId tenant = TenantId.generate();
        Feedback feedback = createFeedback(tenant, "moderation-rollback");
        PostgresModerationDecisionRepository repository = new PostgresModerationDecisionRepository(dataSource);
        ModerationDecision stale = decision(tenant, feedback.id(), ModerationTargetType.FEEDBACK,
                feedback.id().toString(), 7, ModerationAction.HIDE_CONTENT, "stale-key");
        assertThrows(IllegalStateException.class,
                () -> repository.recordAtomically(stale, "stale-key", "d".repeat(64)));
        assertEquals(0, count("feedback_moderation_decisions", tenant));
        assertEquals(1, count("feedback_outbox", tenant));

        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE OR REPLACE FUNCTION reject_moderation_outbox_test() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'forced outbox failure'; END; $$");
            s.execute("CREATE TRIGGER reject_moderation_outbox_test_trigger BEFORE INSERT ON feedback_outbox FOR EACH ROW EXECUTE FUNCTION reject_moderation_outbox_test()");
        }
        try {
            ModerationDecision decision = decision(tenant, feedback.id(), ModerationTargetType.FEEDBACK,
                    feedback.id().toString(), 0, ModerationAction.HIDE_CONTENT, "rollback-key");
            assertThrows(RuntimeException.class,
                    () -> repository.recordAtomically(decision, "rollback-key", "e".repeat(64)));
        } finally {
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.execute("DROP TRIGGER IF EXISTS reject_moderation_outbox_test_trigger ON feedback_outbox");
                s.execute("DROP FUNCTION IF EXISTS reject_moderation_outbox_test()");
            }
        }
        assertEquals(0, count("feedback_moderation_decisions", tenant));
        assertEquals(0, count("feedback_moderation_idempotency", tenant));
        try (Connection c = dataSource.getConnection();
             var s = c.prepareStatement("SELECT moderation_hidden, moderation_version FROM feedback_items WHERE tenant_id = ? AND id = ?")) {
            s.setObject(1, tenant.value());
            s.setObject(2, feedback.id().value());
            try (var row = s.executeQuery()) {
                assertTrue(row.next());
                assertFalse(row.getBoolean(1));
                assertEquals(0, row.getLong(2));
            }
        }
    }


    @Test
    void moderationHistoryIsTenantScopedNewestFirstAndPaginated() {
        TenantId tenant = TenantId.generate();
        TenantId otherTenant = TenantId.generate();
        Feedback feedback = createFeedback(tenant, "history-feedback");
        Feedback other = createFeedback(otherTenant, "history-other-feedback");
        PostgresModerationDecisionRepository repository = new PostgresModerationDecisionRepository(dataSource);

        ModerationDecision first = ModerationDecision.record(tenant, feedback.id(),
                ModerationTargetType.FEEDBACK, feedback.id().toString(),
                ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM,
                new FeedbackActor("staff", "moderator-a"),
                Instant.parse("2026-12-17T10:00:00Z"), 0);
        repository.recordAtomically(first, "history-first", "1".repeat(64));

        ModerationDecision second = ModerationDecision.record(tenant, feedback.id(),
                ModerationTargetType.FEEDBACK, feedback.id().toString(),
                ModerationAction.RESTORE_CONTENT, ModerationReasonCode.FALSE_POSITIVE,
                new FeedbackActor("staff", "moderator-b"),
                Instant.parse("2026-12-17T11:00:00Z"), 1);
        repository.recordAtomically(second, "history-second", "2".repeat(64));

        ModerationDecision unrelated = ModerationDecision.record(otherTenant, other.id(),
                ModerationTargetType.FEEDBACK, other.id().toString(),
                ModerationAction.MARK_AS_SPAM, ModerationReasonCode.SPAM,
                new FeedbackActor("staff", "other-moderator"),
                Instant.parse("2026-12-17T12:00:00Z"), 0);
        repository.recordAtomically(unrelated, "history-other", "3".repeat(64));

        var firstPage = repository.findHistory(tenant, feedback.id(), 2, 0);
        assertEquals(2, firstPage.size());
        assertEquals(second.decisionId(), firstPage.get(0).decisionId());
        assertEquals(first.decisionId(), firstPage.get(1).decisionId());
        assertEquals("moderator-b", firstPage.get(0).moderator().actorId());
        assertTrue(repository.findHistory(otherTenant, feedback.id(), 10, 0).isEmpty());
        assertEquals(1, repository.findHistory(tenant, feedback.id(), 1, 1).size());
    }


    @Test
    void policyEvaluationProvenanceCommitsWithDecisionHistoryAndOutbox() throws Exception {
        TenantId tenant = TenantId.generate();
        Feedback feedback = createFeedback(tenant, "policy-provenance-feedback");
        UUID policyId = UUID.randomUUID();
        ModerationPolicy policy = new ModerationPolicy(policyId, tenant, "Community comments",
                "community", "comment", ModerationTargetType.FEEDBACK, 1, true,
                8500, 95, 2, Instant.parse("2026-12-18T00:00:00Z"), null);
        new PostgresModerationPolicyRepository(dataSource).saveNextVersion(policy, 0);
        ModerationPolicyEvaluation evaluation = policy.evaluate("community", "comment",
                ModerationTargetType.FEEDBACK, 20, 9900, Instant.parse("2026-12-19T00:00:00Z"));
        assertEquals(ModerationPolicyDisposition.AUTO_HIDE, evaluation.disposition());

        ModerationDecision decision = ModerationDecision.record(tenant, feedback.id(),
                ModerationTargetType.FEEDBACK, feedback.id().toString(),
                ModerationAction.HIDE_CONTENT, ModerationReasonCode.SPAM,
                new FeedbackActor("staff", "policy-moderator"),
                Instant.parse("2026-12-19T01:00:00Z"), 0, evaluation);
        PostgresModerationDecisionRepository repository = new PostgresModerationDecisionRepository(dataSource);
        repository.recordAtomically(decision, "policy-provenance-key", "f".repeat(64));

        ModerationDecision fromHistory = repository.findHistory(tenant, feedback.id(), 10, 0).get(0);
        assertEquals(evaluation, fromHistory.policyEvaluation());
        try (Connection c = dataSource.getConnection();
             var query = c.prepareStatement("""
                     SELECT event_type, event_version, payload::text FROM feedback_outbox
                      WHERE tenant_id = ? AND event_id = ?
                     """)) {
            query.setObject(1, tenant.value());
            query.setObject(2, decision.decisionId());
            try (var row = query.executeQuery()) {
                assertTrue(row.next());
                assertEquals("feedback.moderation-decision-recorded.v2", row.getString(1));
                assertEquals(2, row.getInt(2));
                String payload = row.getString(3);
                assertTrue(payload.contains(policyId.toString()));
                assertTrue(payload.contains("AUTO_HIDE"));
                assertTrue(payload.contains("policyVersion"));
                assertFalse(payload.contains("Feedback body"));
            }
        }
    }

    private static Feedback createFeedback(TenantId tenant, String key) {
        Feedback feedback = Feedback.submit(FeedbackId.generate(), tenant,
                new FeedbackActor("user", UUID.randomUUID().toString()), FeedbackKind.BUG,
                FeedbackPriority.NORMAL, "Moderation test", "Feedback body is never copied to event payload.",
                FeedbackContext.empty(), Instant.parse("2026-12-16T09:00:00Z"));
        new PostgresFeedbackRepository(dataSource).save(feedback, key);
        return feedback;
    }

    private static ModerationDecision decision(TenantId tenant, FeedbackId parent,
            ModerationTargetType type, String targetId, long version, ModerationAction action, String key) {
        ModerationReasonCode reason = action == ModerationAction.RESTORE_CONTENT
                || action == ModerationAction.CLEAR_SPAM_FLAG
                ? ModerationReasonCode.FALSE_POSITIVE : ModerationReasonCode.SPAM;
        return ModerationDecision.record(tenant, parent, type, targetId, action, reason,
                new FeedbackActor("staff", "moderator-1"),
                Instant.parse("2026-12-16T10:00:00Z"), version);
    }

    private static int count(String table, TenantId tenant) throws Exception {
        if (!table.matches("feedback_[a-z_]+")) throw new IllegalArgumentException("invalid table");
        try (Connection c = dataSource.getConnection();
             var s = c.prepareStatement("SELECT count(*) FROM " + table + " WHERE tenant_id = ?")) {
            s.setObject(1, tenant.value());
            try (var row = s.executeQuery()) {
                row.next();
                return row.getInt(1);
            }
        }
    }

    private static int version(Path path) {
        String name = path.getFileName().toString();
        return Integer.parseInt(name.substring(1, name.indexOf("__")));
    }
}
