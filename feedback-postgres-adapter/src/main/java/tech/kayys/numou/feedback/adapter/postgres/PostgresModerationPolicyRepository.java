package tech.kayys.numou.feedback.adapter.postgres;

import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicy;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Tenant-scoped PostgreSQL persistence for immutable moderation policy revisions. */
public final class PostgresModerationPolicyRepository implements ModerationPolicyRepository {
    private final DataSource dataSource;

    public PostgresModerationPolicyRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public Optional<ModerationPolicy> find(TenantId tenantId, UUID policyId) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(policyId, "policyId cannot be null");
        String sql = """
                SELECT r.policy_id, r.tenant_id, r.policy_name, r.group_id, r.content_type,
                       r.target_type, r.version, r.enabled, r.auto_hide_confidence_basis_points,
                       r.escalation_risk_threshold, r.required_approvals, r.effective_from, r.effective_until
                  FROM feedback_moderation_policies p
                  JOIN feedback_moderation_policy_revisions r
                    ON r.tenant_id = p.tenant_id AND r.policy_id = p.policy_id
                   AND r.version = p.current_version
                 WHERE p.tenant_id = ? AND p.policy_id = ?
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId.value());
            s.setObject(2, policyId);
            try (ResultSet row = s.executeQuery()) {
                return row.next() ? Optional.of(map(row)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to load moderation policy", e);
        }
    }


    @Override
    public java.util.List<ModerationPolicy> findApplicable(TenantId tenantId, String groupId,
            String contentType, ModerationTargetType targetType, Instant evaluatedAt) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(targetType, "targetType cannot be null");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt cannot be null");
        String sql = """
                SELECT r.policy_id, r.tenant_id, r.policy_name, r.group_id, r.content_type,
                       r.target_type, r.version, r.enabled, r.auto_hide_confidence_basis_points,
                       r.escalation_risk_threshold, r.required_approvals, r.effective_from, r.effective_until
                  FROM feedback_moderation_policies p
                  JOIN feedback_moderation_policy_revisions r
                    ON r.tenant_id = p.tenant_id AND r.policy_id = p.policy_id
                   AND r.version = p.current_version
                 WHERE p.tenant_id = ? AND p.enabled = TRUE AND r.enabled = TRUE
                   AND r.target_type = ?
                   AND (r.group_id IS NULL OR r.group_id = ?)
                   AND (r.content_type IS NULL OR LOWER(r.content_type) = LOWER(?))
                   AND r.effective_from <= ?
                   AND (r.effective_until IS NULL OR r.effective_until > ?)
                 ORDER BY (r.group_id IS NOT NULL) DESC,
                          (r.content_type IS NOT NULL) DESC, r.policy_id
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId.value());
            s.setString(2, targetType.name());
            s.setString(3, groupId);
            s.setString(4, contentType);
            s.setTimestamp(5, Timestamp.from(evaluatedAt));
            s.setTimestamp(6, Timestamp.from(evaluatedAt));
            try (ResultSet rows = s.executeQuery()) {
                java.util.List<ModerationPolicy> result = new java.util.ArrayList<>();
                while (rows.next()) result.add(map(rows));
                return java.util.List.copyOf(result);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to select applicable moderation policies", e);
        }
    }

    @Override
    public java.util.List<ModerationPolicy> findHistory(TenantId tenantId, UUID policyId, int limit, int offset) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(policyId, "policyId cannot be null");
        if (limit < 1 || limit > 101 || offset < 0 || offset > 100000)
            throw new IllegalArgumentException("pagination is outside supported bounds");
        String sql = """
                SELECT policy_id, tenant_id, policy_name, group_id, content_type, target_type,
                       version, enabled, auto_hide_confidence_basis_points, escalation_risk_threshold,
                       required_approvals, effective_from, effective_until
                  FROM feedback_moderation_policy_revisions
                 WHERE tenant_id = ? AND policy_id = ?
                 ORDER BY version DESC
                 LIMIT ? OFFSET ?
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId.value());
            s.setObject(2, policyId);
            s.setInt(3, limit);
            s.setInt(4, offset);
            try (ResultSet rows = s.executeQuery()) {
                java.util.List<ModerationPolicy> result = new java.util.ArrayList<>();
                while (rows.next()) result.add(map(rows));
                return java.util.List.copyOf(result);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to list moderation policy revisions", e);
        }
    }

    @Override
    public ModerationPolicy saveNextVersion(ModerationPolicy policy, int expectedVersion) {
        Objects.requireNonNull(policy, "policy cannot be null");
        if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion cannot be negative");
        if (policy.version() != expectedVersion + 1)
            throw new IllegalArgumentException("Policy version must be expectedVersion + 1");
        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                if (expectedVersion == 0) {
                    insertPointer(c, policy);
                } else {
                    advancePointer(c, policy, expectedVersion);
                }
                insertRevision(c, policy);
                c.commit();
                return policy;
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                if (failure instanceof SQLException sql && isUniqueViolation(sql)) {
                    throw new IllegalStateException("Moderation policy revision already exists or was concurrently created", sql);
                }
                throw failure;
            } finally {
                c.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to save moderation policy revision", e);
        }
    }

    private void insertPointer(Connection c, ModerationPolicy p) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_policies
                    (tenant_id, policy_id, current_version, enabled)
                VALUES (?, ?, ?, ?)
                """)) {
            s.setObject(1, p.tenantId().value());
            s.setObject(2, p.policyId());
            s.setInt(3, p.version());
            s.setBoolean(4, p.enabled());
            if (s.executeUpdate() != 1) throw new SQLException("Unable to create policy pointer");
        }
    }

    private void advancePointer(Connection c, ModerationPolicy p, int expectedVersion) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                UPDATE feedback_moderation_policies
                   SET current_version = ?, enabled = ?, updated_at = CURRENT_TIMESTAMP
                 WHERE tenant_id = ? AND policy_id = ? AND current_version = ?
                """)) {
            s.setInt(1, p.version());
            s.setBoolean(2, p.enabled());
            s.setObject(3, p.tenantId().value());
            s.setObject(4, p.policyId());
            s.setInt(5, expectedVersion);
            if (s.executeUpdate() != 1)
                throw new IllegalStateException("Moderation policy optimistic concurrency conflict");
        }
    }

    private void insertRevision(Connection c, ModerationPolicy p) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_policy_revisions
                    (tenant_id, policy_id, version, policy_name, group_id, content_type,
                     target_type, enabled, auto_hide_confidence_basis_points,
                     escalation_risk_threshold, required_approvals, effective_from, effective_until)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, p.tenantId().value());
            s.setObject(2, p.policyId());
            s.setInt(3, p.version());
            s.setString(4, p.name());
            s.setString(5, p.groupId());
            s.setString(6, p.contentType());
            s.setString(7, p.targetType().name());
            s.setBoolean(8, p.enabled());
            s.setInt(9, p.autoHideConfidenceBasisPoints());
            s.setInt(10, p.escalationRiskThreshold());
            s.setInt(11, p.requiredApprovals());
            s.setTimestamp(12, Timestamp.from(p.effectiveFrom()));
            if (p.effectiveUntil() == null) s.setNull(13, Types.TIMESTAMP_WITH_TIMEZONE);
            else s.setTimestamp(13, Timestamp.from(p.effectiveUntil()));
            if (s.executeUpdate() != 1) throw new SQLException("Unable to append moderation policy revision");
        }
    }

    private static ModerationPolicy map(ResultSet r) throws SQLException {
        Timestamp until = r.getTimestamp("effective_until");
        return new ModerationPolicy(
                r.getObject("policy_id", UUID.class),
                TenantId.of(r.getObject("tenant_id", UUID.class)),
                r.getString("policy_name"), r.getString("group_id"), r.getString("content_type"),
                ModerationTargetType.valueOf(r.getString("target_type")),
                r.getInt("version"), r.getBoolean("enabled"),
                r.getInt("auto_hide_confidence_basis_points"),
                r.getInt("escalation_risk_threshold"), r.getInt("required_approvals"),
                r.getTimestamp("effective_from").toInstant(),
                until == null ? null : until.toInstant());
    }

    private static boolean isUniqueViolation(SQLException e) {
        return "23505".equals(e.getSQLState());
    }
}
