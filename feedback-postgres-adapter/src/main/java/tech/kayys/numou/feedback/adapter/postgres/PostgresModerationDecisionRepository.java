package tech.kayys.numou.feedback.adapter.postgres;

import tech.kayys.numou.feedback.application.command.RecordModerationDecisionResult;
import tech.kayys.numou.feedback.application.port.ModerationDecisionRepository;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.moderation.*;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL implementation for append-only moderation decisions and atomic target state changes. */
public final class PostgresModerationDecisionRepository implements ModerationDecisionRepository {
    private final DataSource dataSource;

    public PostgresModerationDecisionRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public Optional<RecordModerationDecisionResult> findResult(
            TenantId tenantId, String idempotencyKey, String requestFingerprint) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        String key = requireKey(idempotencyKey);
        validateFingerprint(requestFingerprint);
        String sql = """
                SELECT d.decision_id, d.tenant_id, d.feedback_id, d.target_type, d.target_id,
                       d.action, d.reason_code, d.moderator_type, d.moderator_id,
                       d.decided_at, d.expected_resource_version, d.policy_id, d.policy_version,
                       d.policy_disposition, d.policy_risk_score, d.policy_confidence_basis_points,
                       d.workflow_execution_id, d.approvals_received, d.rejections_received, d.approvals_required, d.approval_set_fingerprint
                  FROM feedback_moderation_idempotency i
                  JOIN feedback_moderation_decisions d
                    ON d.tenant_id = i.tenant_id AND d.decision_id = i.decision_id
                 WHERE i.tenant_id = ? AND i.idempotency_key = ?
                   AND i.request_fingerprint = ?
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId.value());
            s.setString(2, key);
            s.setString(3, requestFingerprint);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    assertFingerprintAvailable(c, tenantId.value(), key, requestFingerprint);
                    return Optional.empty();
                }
                return Optional.of(new RecordModerationDecisionResult(map(r), false));
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to read moderation idempotency result", e);
        }
    }

    @Override
    public RecordModerationDecisionResult recordAtomically(
            ModerationDecision decision, String idempotencyKey, String requestFingerprint) {
        Objects.requireNonNull(decision, "decision cannot be null");
        String key = requireKey(idempotencyKey);
        validateFingerprint(requestFingerprint);
        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                Optional<RecordModerationDecisionResult> previous =
                        findResult(c, decision.tenantId().value(), key, requestFingerprint);
                if (previous.isPresent()) {
                    c.rollback();
                    return previous.get().asReplay();
                }

                Target target = lockTarget(c, decision);
                if (target.version != decision.expectedResourceVersion()) {
                    throw new IllegalStateException("Moderation target optimistic concurrency conflict");
                }
                long nextVersion = target.version + 1;
                applyState(c, decision, nextVersion);
                insertDecision(c, decision, nextVersion);
                insertOutbox(c, decision, nextVersion);
                insertIdempotency(c, decision, key, requestFingerprint);
                c.commit();
                return new RecordModerationDecisionResult(decision, false);
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                if (failure instanceof SQLException sql && isUniqueViolation(sql)) {
                    Optional<RecordModerationDecisionResult> raced =
                            findResult(c, decision.tenantId().value(), key, requestFingerprint);
                    if (raced.isPresent()) return raced.get().asReplay();
                }
                throw failure;
            } finally {
                c.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to persist moderation decision", e);
        }
    }

    private Optional<RecordModerationDecisionResult> findResult(
            Connection c, UUID tenantId, String key, String fingerprint) throws SQLException {
        String sql = """
                SELECT d.decision_id, d.tenant_id, d.feedback_id, d.target_type, d.target_id,
                       d.action, d.reason_code, d.moderator_type, d.moderator_id,
                       d.decided_at, d.expected_resource_version, d.policy_id, d.policy_version,
                       d.policy_disposition, d.policy_risk_score, d.policy_confidence_basis_points,
                       d.workflow_execution_id, d.approvals_received, d.rejections_received, d.approvals_required,
                       d.approval_set_fingerprint, i.request_fingerprint
                  FROM feedback_moderation_idempotency i
                  JOIN feedback_moderation_decisions d
                    ON d.tenant_id = i.tenant_id AND d.decision_id = i.decision_id
                 WHERE i.tenant_id = ? AND i.idempotency_key = ?
                """;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId);
            s.setString(2, key);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) return Optional.empty();
                if (!fingerprint.equals(r.getString("request_fingerprint").trim())) {
                    throw new IllegalStateException("Idempotency key is already bound to a different moderation request");
                }
                return Optional.of(new RecordModerationDecisionResult(map(r), false));
            }
        }
    }

    private void assertFingerprintAvailable(Connection c, UUID tenantId, String key, String fingerprint)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                SELECT request_fingerprint FROM feedback_moderation_idempotency
                 WHERE tenant_id = ? AND idempotency_key = ?
                """)) {
            s.setObject(1, tenantId);
            s.setString(2, key);
            try (ResultSet r = s.executeQuery()) {
                if (r.next() && !fingerprint.equals(r.getString(1).trim())) {
                    throw new IllegalStateException("Idempotency key is already bound to a different moderation request");
                }
            }
        }
    }

    private Target lockTarget(Connection c, ModerationDecision d) throws SQLException {
        String sql = switch (d.targetType()) {
            case FEEDBACK -> """
                    SELECT moderation_version, tenant_id
                      FROM feedback_items
                     WHERE tenant_id = ? AND id = ? AND id::text = ?
                     FOR UPDATE
                    """;
            case COMMENT -> """
                    SELECT moderation_version, tenant_id
                      FROM feedback_comments
                     WHERE tenant_id = ? AND feedback_id = ? AND id::text = ?
                     FOR UPDATE
                    """;
            case REVIEW -> throw new UnsupportedOperationException(
                    "Review moderation requires an explicit Feedback-to-review ownership contract");
        };
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, d.tenantId().value());
            if (d.targetType() == ModerationTargetType.FEEDBACK) {
                s.setObject(2, d.feedbackId().value());
                s.setString(3, d.targetId());
            } else if (d.targetType() == ModerationTargetType.COMMENT) {
                s.setObject(2, d.feedbackId().value());
                s.setString(3, d.targetId());
            } else if (d.targetType() == ModerationTargetType.REVIEW) {
                throw new UnsupportedOperationException(
                        "Review moderation requires an explicit Feedback-to-review ownership contract");
            }
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Moderation target not found in tenant/Feedback scope");
                return new Target(r.getLong("moderation_version"));
            }
        }
    }

    private void applyState(Connection c, ModerationDecision d, long nextVersion) throws SQLException {
        String table = switch (d.targetType()) {
            case FEEDBACK -> "feedback_items";
            case COMMENT -> "feedback_comments";
            case REVIEW -> "feedback_reviews";
        };
        String parentPredicate = d.targetType() == ModerationTargetType.COMMENT ? " AND feedback_id = ?" : "";
        String sql = "UPDATE " + table + """
                 SET moderation_hidden = ?, moderation_spam_flagged = ?, moderation_version = ?
                 WHERE tenant_id = ? AND id::text = ?
                """ + parentPredicate + " AND moderation_version = ?";
        boolean hidden;
        boolean spam;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            // Read current flags under the target row lock, then apply only the requested dimension.
            String currentSql = "SELECT moderation_hidden, moderation_spam_flagged FROM " + table
                    + " WHERE tenant_id = ? AND id::text = ?" + parentPredicate;
            boolean currentHidden;
            boolean currentSpam;
            try (PreparedStatement current = c.prepareStatement(currentSql)) {
                current.setObject(1, d.tenantId().value());
                current.setString(2, d.targetId());
                if (d.targetType() == ModerationTargetType.COMMENT) current.setObject(3, d.feedbackId().value());
                try (ResultSet row = current.executeQuery()) {
                    if (!row.next()) throw new IllegalArgumentException("Moderation target disappeared");
                    currentHidden = row.getBoolean("moderation_hidden");
                    currentSpam = row.getBoolean("moderation_spam_flagged");
                }
            }
            hidden = switch (d.action()) {
                case HIDE_CONTENT -> true;
                case RESTORE_CONTENT -> false;
                default -> currentHidden;
            };
            spam = switch (d.action()) {
                case MARK_AS_SPAM -> true;
                case CLEAR_SPAM_FLAG -> false;
                default -> currentSpam;
            };
            s.setBoolean(1, hidden);
            s.setBoolean(2, spam);
            s.setLong(3, nextVersion);
            s.setObject(4, d.tenantId().value());
            s.setString(5, d.targetId());
            int index = 6;
            if (d.targetType() == ModerationTargetType.COMMENT) s.setObject(index++, d.feedbackId().value());
            s.setLong(index, d.expectedResourceVersion());
            if (s.executeUpdate() != 1) throw new IllegalStateException("Moderation target optimistic concurrency conflict");
        }
    }

    private void insertDecision(Connection c, ModerationDecision d, long nextVersion) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_decisions
                    (decision_id, tenant_id, feedback_id, target_type, target_id, action, reason_code,
                     moderator_type, moderator_id, decided_at, expected_resource_version, resulting_resource_version,
                     policy_id, policy_version, policy_disposition, policy_risk_score, policy_confidence_basis_points,
                     workflow_execution_id, approvals_received, rejections_received, approvals_required, approval_set_fingerprint)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, d.decisionId());
            s.setObject(2, d.tenantId().value());
            s.setObject(3, d.feedbackId().value());
            s.setString(4, d.targetType().name());
            s.setString(5, d.targetId());
            s.setString(6, d.action().name());
            s.setString(7, d.reasonCode().name());
            s.setString(8, d.moderator().actorType());
            s.setString(9, d.moderator().actorId());
            s.setTimestamp(10, Timestamp.from(d.decidedAt()));
            s.setLong(11, d.expectedResourceVersion());
            s.setLong(12, nextVersion);
            ModerationPolicyEvaluation evaluation = d.policyEvaluation();
            if (evaluation == null) {
                s.setNull(13, Types.OTHER);
                s.setNull(14, Types.INTEGER);
                s.setNull(15, Types.VARCHAR);
                s.setNull(16, Types.INTEGER);
                s.setNull(17, Types.INTEGER);
            } else {
                s.setObject(13, evaluation.policyId());
                s.setInt(14, evaluation.policyVersion());
                s.setString(15, evaluation.disposition().name());
                s.setInt(16, evaluation.riskScore());
                s.setInt(17, evaluation.confidenceBasisPoints());
            }
            var provenance = d.workflowProvenance();
            if (provenance == null) {
                s.setNull(18, Types.OTHER);
                s.setNull(19, Types.INTEGER);
                s.setNull(20, Types.INTEGER);
                s.setNull(21, Types.INTEGER);
                s.setNull(22, Types.CHAR);
            } else {
                s.setObject(18, provenance.executionId());
                s.setInt(19, provenance.approvalsReceived());
                s.setInt(20, provenance.rejectionsReceived());
                s.setInt(21, provenance.approvalsRequired());
                s.setString(22, provenance.approvalSetFingerprint());
            }
            s.executeUpdate();
        }
    }

    private void insertIdempotency(Connection c, ModerationDecision d, String key, String fingerprint)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_idempotency
                    (tenant_id, idempotency_key, request_fingerprint, decision_id)
                VALUES (?, ?, ?, ?)
                """)) {
            s.setObject(1, d.tenantId().value());
            s.setString(2, key);
            s.setString(3, fingerprint);
            s.setObject(4, d.decisionId());
            s.executeUpdate();
        }
    }

    private void insertOutbox(Connection c, ModerationDecision d, long nextVersion) throws SQLException {
        String payload = "{"
                + "\"decisionId\":" + quote(d.decisionId().toString()) + ","
                + "\"feedbackId\":" + quote(d.feedbackId().toString()) + ","
                + "\"targetType\":" + quote(d.targetType().name()) + ","
                + "\"targetId\":" + quote(d.targetId()) + ","
                + "\"action\":" + quote(d.action().name()) + ","
                + "\"reasonCode\":" + quote(d.reasonCode().name()) + ","
                + "\"resourceVersion\":" + nextVersion
                + policyPayloadFields(d.policyEvaluation())
                + workflowPayloadFields(d.workflowProvenance()) + "}";
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_outbox
                    (event_id, tenant_id, aggregate_id, event_type, event_version, payload, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
                """)) {
            s.setObject(1, d.decisionId());
            s.setObject(2, d.tenantId().value());
            s.setObject(3, d.feedbackId().value());
            boolean hasPolicyProvenance = d.policyEvaluation() != null || d.workflowProvenance() != null;
            s.setString(4, hasPolicyProvenance
                    ? "feedback.moderation-decision-recorded.v2"
                    : "feedback.moderation-decision-recorded.v1");
            s.setInt(5, hasPolicyProvenance ? 2 : 1);
            s.setString(6, payload);
            s.setTimestamp(7, Timestamp.from(d.decidedAt()));
            s.executeUpdate();
        }
    }


    @Override
    public java.util.List<ModerationDecision> findHistory(
            TenantId tenantId, FeedbackId feedbackId, int limit, int offset) {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(feedbackId, "feedbackId cannot be null");
        if (limit < 1 || limit > 101) throw new IllegalArgumentException("limit must be between 1 and 101");
        if (offset < 0 || offset > 100_000) throw new IllegalArgumentException("offset must be between 0 and 100000");
        String sql = """
                SELECT decision_id, tenant_id, feedback_id, target_type, target_id,
                       action, reason_code, moderator_type, moderator_id,
                       decided_at, expected_resource_version, policy_id, policy_version,
                       policy_disposition, policy_risk_score, policy_confidence_basis_points,
                       workflow_execution_id, approvals_received, rejections_received, approvals_required, approval_set_fingerprint
                  FROM feedback_moderation_decisions
                 WHERE tenant_id = ? AND feedback_id = ?
                 ORDER BY decided_at DESC, decision_id DESC
                 LIMIT ? OFFSET ?
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId.value());
            s.setObject(2, feedbackId.value());
            s.setInt(3, limit);
            s.setInt(4, offset);
            try (ResultSet rows = s.executeQuery()) {
                java.util.List<ModerationDecision> result = new java.util.ArrayList<>();
                while (rows.next()) result.add(map(rows));
                return java.util.List.copyOf(result);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to read moderation history", e);
        }
    }

    private static ModerationDecision map(ResultSet r) throws SQLException {
        return new ModerationDecision(
                r.getObject("decision_id", UUID.class),
                TenantId.of(r.getObject("tenant_id", UUID.class)),
                FeedbackId.of(r.getObject("feedback_id", UUID.class)),
                ModerationTargetType.valueOf(r.getString("target_type")),
                r.getString("target_id"),
                ModerationAction.valueOf(r.getString("action")),
                ModerationReasonCode.valueOf(r.getString("reason_code")),
                new FeedbackActor(r.getString("moderator_type"), r.getString("moderator_id")),
                r.getTimestamp("decided_at").toInstant(),
                r.getLong("expected_resource_version"),
                policyEvaluation(r), workflowProvenance(r));
    }

    private static String workflowPayloadFields(ModerationWorkflowDecisionProvenance provenance) {
        if (provenance == null) return "";
        return ",\"workflowExecutionId\":" + quote(provenance.executionId().toString())
                + ",\"approvalsReceived\":" + provenance.approvalsReceived()
                + ",\"rejectionsReceived\":" + provenance.rejectionsReceived()
                + ",\"approvalsRequired\":" + provenance.approvalsRequired()
                + ",\"approvalSetFingerprint\":" + quote(provenance.approvalSetFingerprint());
    }

    private static ModerationWorkflowDecisionProvenance workflowProvenance(ResultSet r) throws SQLException {
        UUID executionId = r.getObject("workflow_execution_id", UUID.class);
        if (executionId == null) return null;
        return new ModerationWorkflowDecisionProvenance(executionId, r.getInt("approvals_received"),
                r.getInt("rejections_received"), r.getInt("approvals_required"),
                r.getString("approval_set_fingerprint").trim());
    }

    private static String policyPayloadFields(ModerationPolicyEvaluation evaluation) {
        if (evaluation == null) return "";
        return ",\"policyId\":" + quote(evaluation.policyId().toString())
                + ",\"policyVersion\":" + evaluation.policyVersion()
                + ",\"policyDisposition\":" + quote(evaluation.disposition().name())
                + ",\"policyRiskScore\":" + evaluation.riskScore()
                + ",\"policyConfidenceBasisPoints\":" + evaluation.confidenceBasisPoints();
    }

    private static ModerationPolicyEvaluation policyEvaluation(ResultSet r) throws SQLException {
        UUID policyId = r.getObject("policy_id", UUID.class);
        if (policyId == null) return null;
        return new ModerationPolicyEvaluation(policyId, r.getInt("policy_version"),
                ModerationPolicyDisposition.valueOf(r.getString("policy_disposition")),
                r.getInt("policy_risk_score"), r.getInt("policy_confidence_basis_points"));
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String requireKey(String key) {
        if (key == null || key.isBlank() || key.trim().length() > 200) {
            throw new IllegalArgumentException("idempotencyKey must contain 1..200 characters");
        }
        return key.trim();
    }

    private static void validateFingerprint(String fingerprint) {
        if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("requestFingerprint must be lowercase SHA-256 hex");
        }
    }

    private static boolean isUniqueViolation(SQLException failure) {
        return "23505".equals(failure.getSQLState());
    }

    private record Target(long version) {}
}
