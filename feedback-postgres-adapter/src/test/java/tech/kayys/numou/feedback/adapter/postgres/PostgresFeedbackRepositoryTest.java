package tech.kayys.numou.feedback.adapter.postgres;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.feedback.domain.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import java.util.Comparator;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class PostgresFeedbackRepositoryTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @BeforeAll
    static void setUpSchema() throws Exception {
        migrate(dataSource());
    }

    @Test
    void savesAggregateOutboxAndIdempotencyAtomically() throws Exception {
        DataSource dataSource = dataSource();
        PostgresFeedbackRepository repository = new PostgresFeedbackRepository(dataSource);
        TenantId tenantId = TenantId.generate();
        Instant now = Instant.parse("2026-11-11T04:00:00Z");
        Feedback feedback = Feedback.submit(FeedbackId.generate(), tenantId,
                new FeedbackActor("user", UUID.randomUUID().toString()),
                FeedbackKind.BUG, FeedbackPriority.HIGH, "Checkout error",
                "Checkout fails on submit.",
                new FeedbackContext("pos", "checkout", "submit", "order", "order:1", "1.0.0"), now);

        FeedbackId first = repository.save(feedback, "submit-001");
        Feedback retry = Feedback.submit(FeedbackId.generate(), tenantId,
                new FeedbackActor("user", "different-actor"), FeedbackKind.BUG,
                FeedbackPriority.HIGH, "Different retry payload",
                "This must not create a second item.", FeedbackContext.empty(), now);
        FeedbackId second = repository.save(retry, "submit-001");

        assertEquals(first, second);
        Feedback loaded = repository.findById(tenantId, first).orElseThrow();
        assertEquals(FeedbackStatus.SUBMITTED, loaded.status());
        assertEquals(FeedbackKind.BUG, loaded.kind());
        assertEquals("order:1", loaded.context().recordReference());
        assertTrue(loaded.getDomainEvents().isEmpty());

        try (Connection c = dataSource.getConnection();
             var s = c.prepareStatement("""
                     SELECT (SELECT count(*) FROM feedback_items WHERE tenant_id = ?),
                            (SELECT count(*) FROM feedback_idempotency WHERE tenant_id = ?),
                            (SELECT count(*) FROM feedback_outbox WHERE tenant_id = ?)
                     """)) {
            s.setObject(1, tenantId.value());
            s.setObject(2, tenantId.value());
            s.setObject(3, tenantId.value());
            try (var rows = s.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
                assertEquals(1, rows.getInt(2));
                assertEquals(1, rows.getInt(3));
            }
        }

        assertTrue(repository.findById(TenantId.generate(), first).isEmpty());
        assertTrue(repository.findPublicById(tenantId, first).isPresent());
        try (Connection c = dataSource.getConnection();
             var hide = c.prepareStatement("""
                     UPDATE feedback_items SET moderation_hidden = TRUE
                      WHERE tenant_id = ? AND id = ?
                     """)) {
            hide.setObject(1, tenantId.value());
            hide.setObject(2, first.value());
            assertEquals(1, hide.executeUpdate());
        }
        assertTrue(repository.findById(tenantId, first).isPresent(),
                "staff lookup remains available for authorized internal workflows");
        assertTrue(repository.findPublicById(tenantId, first).isEmpty(),
                "public lookup must suppress moderated content");

    }

    @Test
    void idempotencyKeysAreScopedToTenant() {
        DataSource dataSource = dataSource();
        PostgresFeedbackRepository repository = new PostgresFeedbackRepository(dataSource);
        Instant now = Instant.parse("2026-11-11T04:00:00Z");
        TenantId tenantA = TenantId.generate();
        TenantId tenantB = TenantId.generate();

        Feedback first = Feedback.submit(FeedbackId.generate(), tenantA,
                new FeedbackActor("user", "a"), FeedbackKind.COMMENT, FeedbackPriority.NORMAL,
                "A", "Tenant A feedback", FeedbackContext.empty(), now);
        Feedback second = Feedback.submit(FeedbackId.generate(), tenantB,
                new FeedbackActor("user", "b"), FeedbackKind.COMMENT, FeedbackPriority.NORMAL,
                "B", "Tenant B feedback", FeedbackContext.empty(), now);

        FeedbackId a = repository.save(first, "same-key");
        FeedbackId b = repository.save(second, "same-key");

        assertNotEquals(a, b);
        assertTrue(repository.findById(tenantA, b).isEmpty());
        assertTrue(repository.findById(tenantB, a).isEmpty());
    }


    @Test
    void persistsLifecycleStateOutboxAndIdempotencyInOneTransaction() throws Exception {
        DataSource ds = dataSource();
        PostgresFeedbackRepository repository = new PostgresFeedbackRepository(ds);
        TenantId tenant = TenantId.generate();
        Feedback created = submit(tenant, "Lifecycle", "private body");
        FeedbackId id = repository.save(created, "submit-lifecycle");
        Feedback aggregate = repository.findById(tenant, id).orElseThrow();
        aggregate.triage(Instant.parse("2026-12-12T10:00:01Z"));

        var result = repository.updateLifecycle(aggregate, 0, "triage-001", "a".repeat(64));

        assertEquals(1, result.version());
        assertFalse(result.replayed());
        assertTrue(aggregate.getDomainEvents().isEmpty());
        Feedback persisted = repository.findById(tenant, id).orElseThrow();
        assertEquals(FeedbackStatus.TRIAGED, persisted.status());
        assertEquals(1, persisted.version());
        assertEquals(2, count(ds, "feedback_outbox", tenant));
        assertTrue(repository.findLifecycleResult(tenant, "triage-001", "a".repeat(64)).isPresent());
        try (Connection c = ds.getConnection();
             var statement = c.prepareStatement(
                     "SELECT payload::text FROM feedback_outbox WHERE tenant_id = ? ORDER BY occurred_at DESC LIMIT 1")) {
            statement.setObject(1, tenant.value());
            try (var rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertFalse(rows.getString(1).contains("private body"));
                assertTrue(rows.getString(1).contains("TRIAGED"));
            }
        }
    }

    @Test
    void lifecycleRetryReturnsStoredResultWithoutDuplicatingOutboxEvent() throws Exception {
        DataSource ds = dataSource();
        PostgresFeedbackRepository repository = new PostgresFeedbackRepository(ds);
        TenantId tenant = TenantId.generate();
        FeedbackId id = repository.save(submit(tenant, "Retry", "body"), "submit-retry");
        Feedback aggregate = repository.findById(tenant, id).orElseThrow();
        aggregate.triage(Instant.parse("2026-12-12T10:00:02Z"));

        var first = repository.updateLifecycle(aggregate, 0, "triage-retry", "b".repeat(64));
        var retry = repository.updateLifecycle(aggregate, 0, "triage-retry", "b".repeat(64));

        assertFalse(first.replayed());
        assertTrue(retry.replayed());
        assertEquals(first.version(), retry.version());
        assertEquals(2, count(ds, "feedback_outbox", tenant));
        assertThrows(IllegalStateException.class, () ->
                repository.findLifecycleResult(tenant, "triage-retry", "c".repeat(64)));
    }

    @Test
    void rejectsConcurrentStaleAggregateUpdateWithoutOverwritingWinner() {
        PostgresFeedbackRepository repository = new PostgresFeedbackRepository(dataSource());
        TenantId tenant = TenantId.generate();
        FeedbackId id = repository.save(submit(tenant, "Concurrent", "body"), "submit-concurrent");
        Feedback first = repository.findById(tenant, id).orElseThrow();
        Feedback stale = repository.findById(tenant, id).orElseThrow();
        first.triage(Instant.parse("2026-12-12T10:00:03Z"));
        stale.triage(Instant.parse("2026-12-12T10:00:04Z"));

        repository.updateLifecycle(first, 0, "concurrent-first", "d".repeat(64));
        assertThrows(IllegalStateException.class, () -> repository.updateLifecycle(
                stale, 0, "concurrent-stale", "e".repeat(64)));

        Feedback persisted = repository.findById(tenant, id).orElseThrow();
        assertEquals(FeedbackStatus.TRIAGED, persisted.status());
        assertEquals(1, persisted.version());
        assertFalse(stale.getDomainEvents().isEmpty());
    }

    @Test
    void rollsBackAggregateAndIdempotencyWhenOutboxInsertFails() throws Exception {
        DataSource ds = dataSource();
        PostgresFeedbackRepository repository = new PostgresFeedbackRepository(ds);
        TenantId tenant = TenantId.generate();
        FeedbackId id = repository.save(submit(tenant, "Rollback", "body"), "submit-rollback");
        Feedback aggregate = repository.findById(tenant, id).orElseThrow();
        aggregate.triage(Instant.parse("2026-12-12T10:00:05Z"));

        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE OR REPLACE FUNCTION reject_feedback_outbox_test() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'forced outbox failure'; END; $$");
            s.execute("CREATE TRIGGER reject_feedback_outbox_test_trigger BEFORE INSERT ON feedback_outbox FOR EACH ROW EXECUTE FUNCTION reject_feedback_outbox_test()");
        }
        try {
            assertThrows(RuntimeException.class, () -> repository.updateLifecycle(
                    aggregate, 0, "rollback-key", "f".repeat(64)));
        } finally {
            try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
                s.execute("DROP TRIGGER IF EXISTS reject_feedback_outbox_test_trigger ON feedback_outbox");
                s.execute("DROP FUNCTION IF EXISTS reject_feedback_outbox_test()");
            }
        }

        assertEquals(FeedbackStatus.SUBMITTED, repository.findById(tenant, id).orElseThrow().status());
        assertEquals(0, count(ds, "feedback_lifecycle_idempotency", tenant));
        assertEquals(1, count(ds, "feedback_outbox", tenant));
        assertFalse(aggregate.getDomainEvents().isEmpty());
    }

    private static int count(DataSource ds, String table, TenantId tenant) throws Exception {
        if (!table.matches("feedback_[a-z_]+")) throw new IllegalArgumentException("unexpected table");
        try (Connection c = ds.getConnection();
             var s = c.prepareStatement("SELECT count(*) FROM " + table + " WHERE tenant_id = ?")) {
            s.setObject(1, tenant.value());
            try (var rows = s.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private static Feedback submit(TenantId tenant, String title, String description) {
        return Feedback.submit(FeedbackId.generate(), tenant,
                new FeedbackActor("user", UUID.randomUUID().toString()),
                FeedbackKind.BUG, FeedbackPriority.HIGH, title, description,
                FeedbackContext.empty(), Instant.parse("2026-12-12T10:00:00Z"));
    }

    private static DataSource dataSource() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setURL(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        return ds;
    }

    private static void migrate(DataSource dataSource) throws Exception {
        Path directory = Path.of("src/main/resources/db/migration");
        try (var files = Files.list(directory)) {
            for (Path migration : files
                    .filter(p -> p.getFileName().toString().matches("V[0-9]+__.*\\.sql"))
                    .sorted(Comparator.comparingInt(PostgresFeedbackRepositoryTest::migrationVersion))
                    .toList()) {
                String sql = Files.readString(migration);
                try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                    for (String statement : sql.split(";")) {
                        if (!statement.isBlank()) s.execute(statement);
                    }
                }
            }
        }
    }

    private static int migrationVersion(Path path) {
        String name = path.getFileName().toString();
        return Integer.parseInt(name.substring(1, name.indexOf("__")));
    }
}
