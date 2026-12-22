package tech.kayys.numou.feedback.adapter.postgres;

import tech.kayys.numou.feedback.application.command.ModerationPolicyExecutionResult;
import tech.kayys.numou.feedback.application.port.ModerationPolicyExecutionRepository;
import tech.kayys.numou.feedback.domain.moderation.ModerationAction;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyDisposition;
import tech.kayys.numou.feedback.domain.moderation.ModerationPolicyExecution;
import tech.kayys.numou.feedback.domain.moderation.ModerationReasonCode;
import tech.kayys.numou.feedback.domain.moderation.ModerationTargetType;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.sql.*;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Executes policy outcomes in one PostgreSQL transaction. The transaction never invokes
 * Workflow or another remote service; it commits a privacy-safe outbox event for delivery.
 */
public final class PostgresModerationPolicyExecutionRepository implements ModerationPolicyExecutionRepository {
    private final DataSource dataSource;

    public PostgresModerationPolicyExecutionRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public Optional<ModerationPolicyExecutionResult> findResult(
            TenantId tenantId, String idempotencyKey, String fingerprint) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        String key = requireKey(idempotencyKey);
        validateFingerprint(fingerprint);
        try (Connection c = dataSource.getConnection()) {
            return findResult(c, tenantId.value(), key, fingerprint);
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to read policy execution idempotency result", e);
        }
    }

    @Override
    public ModerationPolicyExecutionResult executeAtomically(
            ModerationPolicyExecution execution, String idempotencyKey, String fingerprint) {
        Objects.requireNonNull(execution, "execution cannot be null");
        String key = requireKey(idempotencyKey);
        validateFingerprint(fingerprint);
        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                // The deferred FK allows reservation before target mutation; concurrent reuse blocks
                // on the tenant/key primary key before either request can apply an outcome.
                insertIdempotency(c, execution, key, fingerprint);
                assertCurrentPolicyRevision(c, execution);
                TargetState target = lockTarget(c, execution);
                if (target.version != execution.expectedResourceVersion())
                    throw new IllegalStateException("Moderation target optimistic concurrency conflict");

                boolean hide = execution.evaluation().disposition() == ModerationPolicyDisposition.AUTO_HIDE;
                long resultingVersion = hide ? target.version + 1 : target.version;
                if (hide) {
                    applyHide(c, execution, resultingVersion, target.spamFlagged);
                    insertModerationDecision(c, execution, resultingVersion);
                }
                insertExecution(c, execution, resultingVersion);
                insertOutbox(c, execution, resultingVersion);
                c.commit();
                return new ModerationPolicyExecutionResult(execution.executionId(),
                        execution.evaluation().disposition(), resultingVersion, false);
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                if (failure instanceof SQLException sql && isUniqueViolation(sql)) {
                    Optional<ModerationPolicyExecutionResult> existing =
                            findResult(c, execution.tenantId().value(), key, fingerprint);
                    if (existing.isPresent()) return existing.get().asReplay();
                }
                throw failure;
            } finally {
                c.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to execute moderation policy atomically", e);
        }
    }

    private Optional<ModerationPolicyExecutionResult> findResult(
            Connection c, UUID tenantId, String key, String fingerprint) throws SQLException {
        String sql = """
                SELECT i.request_fingerprint, e.execution_id, e.disposition, e.resulting_resource_version
                  FROM feedback_moderation_policy_execution_idempotency i
                  JOIN feedback_moderation_policy_executions e
                    ON e.tenant_id = i.tenant_id AND e.execution_id = i.execution_id
                 WHERE i.tenant_id = ? AND i.idempotency_key = ?
                """;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId);
            s.setString(2, key);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) return Optional.empty();
                if (!fingerprint.equals(r.getString("request_fingerprint").trim()))
                    throw new IllegalStateException("Idempotency key is already bound to a different policy execution");
                return Optional.of(new ModerationPolicyExecutionResult(
                        r.getObject("execution_id", UUID.class),
                        ModerationPolicyDisposition.valueOf(r.getString("disposition")),
                        r.getLong("resulting_resource_version"), false));
            }
        }
    }

    private void insertIdempotency(Connection c, ModerationPolicyExecution e, String key, String fingerprint)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_policy_execution_idempotency
                    (tenant_id, idempotency_key, request_fingerprint, execution_id)
                VALUES (?, ?, ?, ?)
                """)) {
            s.setObject(1, e.tenantId().value());
            s.setString(2, key);
            s.setString(3, fingerprint);
            s.setObject(4, e.executionId());
            s.executeUpdate();
        }
    }

    private void assertCurrentPolicyRevision(Connection c, ModerationPolicyExecution e) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                SELECT current_version, enabled
                  FROM feedback_moderation_policies
                 WHERE tenant_id = ? AND policy_id = ?
                 FOR SHARE
                """)) {
            s.setObject(1, e.tenantId().value());
            s.setObject(2, e.evaluation().policyId());
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || !r.getBoolean("enabled")
                        || r.getInt("current_version") != e.evaluation().policyVersion()) {
                    throw new IllegalStateException("Moderation policy changed or was disabled before execution");
                }
            }
        }
    }

    private TargetState lockTarget(Connection c, ModerationPolicyExecution e) throws SQLException {
        String sql = switch (e.targetType()) {
            case FEEDBACK -> """
                    SELECT moderation_version, moderation_spam_flagged
                      FROM feedback_items
                     WHERE tenant_id = ? AND id = ? AND id::text = ?
                     FOR UPDATE
                    """;
            case COMMENT -> """
                    SELECT moderation_version, moderation_spam_flagged
                      FROM feedback_comments
                     WHERE tenant_id = ? AND feedback_id = ? AND id::text = ?
                     FOR UPDATE
                    """;
            case REVIEW -> throw new UnsupportedOperationException(
                    "Review policy execution requires an explicit Feedback-to-review ownership contract");
        };
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, e.tenantId().value());
            if (e.targetType() == ModerationTargetType.FEEDBACK) {
                s.setObject(2, e.feedbackId().value());
                s.setString(3, e.targetId());
            } else {
                s.setObject(2, e.feedbackId().value());
                s.setString(3, e.targetId());
            }
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Moderation target not found in tenant/Feedback scope");
                return new TargetState(r.getLong("moderation_version"), r.getBoolean("moderation_spam_flagged"));
            }
        }
    }

    private void applyHide(Connection c, ModerationPolicyExecution e, long nextVersion, boolean spamFlagged)
            throws SQLException {
        String table = e.targetType() == ModerationTargetType.FEEDBACK ? "feedback_items" : "feedback_comments";
        String parent = e.targetType() == ModerationTargetType.COMMENT ? " AND feedback_id = ?" : "";
        String sql = "UPDATE " + table + """
                 SET moderation_hidden = TRUE, moderation_spam_flagged = ?, moderation_version = ?
                 WHERE tenant_id = ? AND id::text = ?
                """ + parent + " AND moderation_version = ?";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setBoolean(1, spamFlagged);
            s.setLong(2, nextVersion);
            s.setObject(3, e.tenantId().value());
            s.setString(4, e.targetId());
            int index = 5;
            if (e.targetType() == ModerationTargetType.COMMENT) s.setObject(index++, e.feedbackId().value());
            s.setLong(index, e.expectedResourceVersion());
            if (s.executeUpdate() != 1) throw new IllegalStateException("Moderation target optimistic concurrency conflict");
        }
    }

    private void insertExecution(Connection c, ModerationPolicyExecution e, long resultingVersion)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_policy_executions
                    (execution_id, tenant_id, feedback_id, target_type, target_id, actor_id,
                     policy_id, policy_version, disposition, risk_score, confidence_basis_points,
                     required_approvals, expected_resource_version, resulting_resource_version, evaluated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, e.executionId());
            s.setObject(2, e.tenantId().value());
            s.setObject(3, e.feedbackId().value());
            s.setString(4, e.targetType().name());
            s.setString(5, e.targetId());
            s.setString(6, e.actorId());
            s.setObject(7, e.evaluation().policyId());
            s.setInt(8, e.evaluation().policyVersion());
            s.setString(9, e.evaluation().disposition().name());
            s.setInt(10, e.evaluation().riskScore());
            s.setInt(11, e.evaluation().confidenceBasisPoints());
            s.setInt(12, e.requiredApprovals());
            s.setLong(13, e.expectedResourceVersion());
            s.setLong(14, resultingVersion);
            s.setTimestamp(15, Timestamp.from(e.evaluatedAt()));
            s.executeUpdate();
        }
    }

    private void insertModerationDecision(Connection c, ModerationPolicyExecution e, long resultingVersion)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_decisions
                    (decision_id, tenant_id, feedback_id, target_type, target_id, action, reason_code,
                     moderator_type, moderator_id, decided_at, expected_resource_version, resulting_resource_version,
                     policy_id, policy_version, policy_disposition, policy_risk_score, policy_confidence_basis_points)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, e.executionId());
            s.setObject(2, e.tenantId().value());
            s.setObject(3, e.feedbackId().value());
            s.setString(4, e.targetType().name());
            s.setString(5, e.targetId());
            s.setString(6, ModerationAction.HIDE_CONTENT.name());
            s.setString(7, ModerationReasonCode.OTHER_POLICY_VIOLATION.name());
            s.setString(8, "system");
            s.setString(9, e.actorId());
            s.setTimestamp(10, Timestamp.from(e.evaluatedAt()));
            s.setLong(11, e.expectedResourceVersion());
            s.setLong(12, resultingVersion);
            s.setObject(13, e.evaluation().policyId());
            s.setInt(14, e.evaluation().policyVersion());
            s.setString(15, e.evaluation().disposition().name());
            s.setInt(16, e.evaluation().riskScore());
            s.setInt(17, e.evaluation().confidenceBasisPoints());
            s.executeUpdate();
        }
    }

    private void insertOutbox(Connection c, ModerationPolicyExecution e, long resultingVersion) throws SQLException {
        ModerationPolicyDisposition disposition = e.evaluation().disposition();
        String eventType = switch (disposition) {
            case AUTO_HIDE -> "feedback.moderation-decision-recorded.v2";
            case ESCALATE -> "feedback.moderation-escalation-requested.v1";
            case MANUAL_REVIEW -> "feedback.moderation-review-requested.v1";
            case NO_MATCH -> throw new IllegalArgumentException("NO_MATCH cannot be persisted");
        };
        String payload;
        if (disposition == ModerationPolicyDisposition.AUTO_HIDE) {
            // Preserve the established v2 decision event contract consumed by existing integrations.
            payload = "{"
                    + "\"executionId\":" + quote(e.executionId().toString()) + ","
                    + "\"decisionId\":" + quote(e.executionId().toString()) + ","
                    + "\"feedbackId\":" + quote(e.feedbackId().toString()) + ","
                    + "\"targetType\":" + quote(e.targetType().name()) + ","
                    + "\"targetId\":" + quote(e.targetId()) + ","
                    + "\"action\":" + quote(ModerationAction.HIDE_CONTENT.name()) + ","
                    + "\"reasonCode\":" + quote(ModerationReasonCode.OTHER_POLICY_VIOLATION.name()) + ","
                    + "\"resourceVersion\":" + resultingVersion + ","
                    + "\"expectedResourceVersion\":" + e.expectedResourceVersion() + ","
                    + "\"policyId\":" + quote(e.evaluation().policyId().toString()) + ","
                    + "\"policyVersion\":" + e.evaluation().policyVersion() + ","
                    + "\"policyDisposition\":" + quote(disposition.name()) + ","
                    + "\"policyRiskScore\":" + e.evaluation().riskScore() + ","
                    + "\"policyConfidenceBasisPoints\":" + e.evaluation().confidenceBasisPoints() + ","
                    + "\"requiredApprovals\":" + e.requiredApprovals()
                    + "}";
        } else {
            payload = "{"
                    + "\"executionId\":" + quote(e.executionId().toString()) + ","
                    + "\"feedbackId\":" + quote(e.feedbackId().toString()) + ","
                    + "\"targetType\":" + quote(e.targetType().name()) + ","
                    + "\"targetId\":" + quote(e.targetId()) + ","
                    + "\"policyId\":" + quote(e.evaluation().policyId().toString()) + ","
                    + "\"policyVersion\":" + e.evaluation().policyVersion() + ","
                    + "\"disposition\":" + quote(disposition.name()) + ","
                    + "\"riskScore\":" + e.evaluation().riskScore() + ","
                    + "\"confidenceBasisPoints\":" + e.evaluation().confidenceBasisPoints() + ","
                    + "\"requiredApprovals\":" + e.requiredApprovals() + ","
                    + "\"expectedResourceVersion\":" + e.expectedResourceVersion() + ","
                    + "\"resultingResourceVersion\":" + resultingVersion
                    + "}";
        }
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_outbox
                    (event_id, tenant_id, aggregate_id, event_type, event_version, payload, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
                """)) {
            s.setObject(1, e.executionId());
            s.setObject(2, e.tenantId().value());
            s.setObject(3, e.feedbackId().value());
            s.setString(4, eventType);
            s.setInt(5, disposition == ModerationPolicyDisposition.AUTO_HIDE ? 2 : 1);
            s.setString(6, payload);
            s.setTimestamp(7, Timestamp.from(e.evaluatedAt()));
            s.executeUpdate();
        }
    }

    private static String quote(String value) {
        StringBuilder json = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (ch < 0x20) json.append(String.format("\\u%04x", (int) ch));
                    else json.append(ch);
                }
            }
        }
        return json.append('"').toString();
    }

    private static String requireKey(String key) {
        if (key == null || key.isBlank() || key.trim().length() > 200)
            throw new IllegalArgumentException("idempotencyKey must contain 1..200 characters");
        return key.trim();
    }
    private static void validateFingerprint(String fingerprint) {
        if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("fingerprint must be lowercase SHA-256 hex");
    }
    private static boolean isUniqueViolation(SQLException e) { return "23505".equals(e.getSQLState()); }
    private record TargetState(long version, boolean spamFlagged) { }
}
