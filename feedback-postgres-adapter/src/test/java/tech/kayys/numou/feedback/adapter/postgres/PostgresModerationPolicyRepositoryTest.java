package tech.kayys.numou.feedback.adapter.postgres;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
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
class PostgresModerationPolicyRepositoryTest {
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
                    .sorted(Comparator.comparingInt(p -> Integer.parseInt(
                            p.getFileName().toString().substring(1, p.getFileName().toString().indexOf("__")))))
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
    void savesAndReadsCurrentRevisionWithinTenant() {
        TenantId tenant = TenantId.generate();
        UUID id = UUID.randomUUID();
        PostgresModerationPolicyRepository repository = new PostgresModerationPolicyRepository(dataSource);
        ModerationPolicy first = policy(tenant, id, 1, "Initial policy", true);
        assertEquals(first, repository.saveNextVersion(first, 0));
        assertEquals(first, repository.find(tenant, id).orElseThrow());
        assertTrue(repository.find(TenantId.generate(), id).isEmpty());
    }

    @Test
    void appendsRevisionAndKeepsHistoryImmutable() throws Exception {
        TenantId tenant = TenantId.generate();
        UUID id = UUID.randomUUID();
        PostgresModerationPolicyRepository repository = new PostgresModerationPolicyRepository(dataSource);
        repository.saveNextVersion(policy(tenant, id, 1, "Initial", true), 0);
        ModerationPolicy second = policy(tenant, id, 2, "Updated", false);
        repository.saveNextVersion(second, 1);
        assertEquals(second, repository.find(tenant, id).orElseThrow());

        try (Connection c = dataSource.getConnection();
             var update = c.prepareStatement("""
                     UPDATE feedback_moderation_policy_revisions
                        SET policy_name = 'tampered'
                      WHERE tenant_id = ? AND policy_id = ? AND version = 1
                     """)) {
            update.setObject(1, tenant.value());
            update.setObject(2, id);
            assertEquals(0, update.executeUpdate());
        }
        try (Connection c = dataSource.getConnection();
             var query = c.prepareStatement("""
                     SELECT policy_name FROM feedback_moderation_policy_revisions
                      WHERE tenant_id = ? AND policy_id = ? AND version = 1
                     """)) {
            query.setObject(1, tenant.value());
            query.setObject(2, id);
            try (var row = query.executeQuery()) {
                assertTrue(row.next());
                assertEquals("Initial", row.getString(1));
            }
        }
    }

    @Test
    void rejectsStaleRevisionAndDoesNotChangeCurrentPointer() {
        TenantId tenant = TenantId.generate();
        UUID id = UUID.randomUUID();
        PostgresModerationPolicyRepository repository = new PostgresModerationPolicyRepository(dataSource);
        repository.saveNextVersion(policy(tenant, id, 1, "Initial", true), 0);
        repository.saveNextVersion(policy(tenant, id, 2, "Second", true), 1);
        assertThrows(IllegalStateException.class,
                () -> repository.saveNextVersion(policy(tenant, id, 2, "Stale writer", false), 1));
        assertEquals("Second", repository.find(tenant, id).orElseThrow().name());
        assertEquals(2, revisionCount(tenant, id));
    }

    @Test
    void duplicateInitialInsertCannotReplaceAnotherTenantPolicy() {
        TenantId tenant = TenantId.generate();
        UUID id = UUID.randomUUID();
        PostgresModerationPolicyRepository repository = new PostgresModerationPolicyRepository(dataSource);
        repository.saveNextVersion(policy(tenant, id, 1, "Tenant A", true), 0);
        assertThrows(IllegalStateException.class,
                () -> repository.saveNextVersion(policy(tenant, id, 1, "Duplicate", true), 0));
        assertEquals("Tenant A", repository.find(tenant, id).orElseThrow().name());
    }


    @Test
    void findsOnlyCurrentEnabledPoliciesMatchingTenantScopeAndEffectivePeriod() {
        TenantId tenant = TenantId.generate();
        UUID exactId = UUID.randomUUID();
        UUID broadId = UUID.randomUUID();
        UUID disabledId = UUID.randomUUID();
        UUID otherTenantId = UUID.randomUUID();
        PostgresModerationPolicyRepository repository = new PostgresModerationPolicyRepository(dataSource);
        Instant now = Instant.parse("2026-12-19T12:00:00Z");
        repository.saveNextVersion(scopedPolicy(tenant, exactId, 1, "exact", true,
                "community", "comment", now.minusSeconds(60), null), 0);
        repository.saveNextVersion(scopedPolicy(tenant, broadId, 1, "broad", true,
                null, null, now.minusSeconds(60), null), 0);
        repository.saveNextVersion(scopedPolicy(tenant, disabledId, 1, "disabled", false,
                "community", "comment", now.minusSeconds(60), null), 0);
        repository.saveNextVersion(scopedPolicy(TenantId.generate(), otherTenantId, 1, "other tenant", true,
                "community", "comment", now.minusSeconds(60), null), 0);

        var found = repository.findApplicable(tenant, "community", "COMMENT",
                ModerationTargetType.COMMENT, now);
        assertEquals(2, found.size());
        assertEquals(exactId, found.get(0).policyId());
        assertEquals(broadId, found.get(1).policyId());
    }

    @Test
    void excludesPoliciesOutsideEffectivePeriod() {
        TenantId tenant = TenantId.generate();
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-19T12:00:00Z");
        PostgresModerationPolicyRepository repository = new PostgresModerationPolicyRepository(dataSource);
        repository.saveNextVersion(scopedPolicy(tenant, id, 1, "expired", true,
                null, null, now.minusSeconds(3600), now.minusSeconds(1)), 0);
        assertTrue(repository.findApplicable(tenant, null, null, ModerationTargetType.COMMENT, now).isEmpty());
    }

    private static ModerationPolicy scopedPolicy(TenantId tenant, UUID id, int version, String name,
            boolean enabled, String group, String contentType, Instant from, Instant until) {
        return new ModerationPolicy(id, tenant, name, group, contentType,
                ModerationTargetType.COMMENT, version, enabled, 9000, 95, 2, from, until);
    }

    @Test
    void policyRevisionHistoryIsTenantScopedNewestFirstAndBounded() {
        TenantId tenant = TenantId.generate();
        UUID id = UUID.randomUUID();
        PostgresModerationPolicyRepository repository = new PostgresModerationPolicyRepository(dataSource);
        repository.saveNextVersion(policy(tenant, id, 1, "First", true), 0);
        repository.saveNextVersion(policy(tenant, id, 2, "Second", true), 1);
        repository.saveNextVersion(policy(tenant, id, 3, "Third", false), 2);

        var page = repository.findHistory(tenant, id, 2, 0);
        assertEquals(2, page.size());
        assertEquals(3, page.get(0).version());
        assertEquals(2, page.get(1).version());
        assertEquals(1, repository.findHistory(tenant, id, 1, 2).size());
        assertTrue(repository.findHistory(TenantId.generate(), id, 10, 0).isEmpty());
    }

    private static long revisionCount(TenantId tenant, UUID id) {
        try (Connection c = dataSource.getConnection();
             var s = c.prepareStatement("""
                     SELECT COUNT(*) FROM feedback_moderation_policy_revisions
                      WHERE tenant_id = ? AND policy_id = ?
                     """)) {
            s.setObject(1, tenant.value());
            s.setObject(2, id);
            try (var row = s.executeQuery()) { row.next(); return row.getLong(1); }
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static ModerationPolicy policy(TenantId tenant, UUID id, int version, String name, boolean enabled) {
        return new ModerationPolicy(id, tenant, name, "community", "comment",
                ModerationTargetType.COMMENT, version, enabled, 9000, 95, 2,
                Instant.parse("2026-12-19T00:00:00Z"), null);
    }
}
