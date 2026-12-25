package tech.kayys.numou.feedback.adapter.postgres;

import tech.kayys.numou.feedback.application.command.ModerationWorkflowApprovalSummary;
import tech.kayys.numou.feedback.application.command.RecordModerationWorkflowApprovalResult;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalRepository;
import tech.kayys.numou.feedback.domain.FeedbackActor;
import tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowApproval;
import tech.kayys.numou.feedback.domain.moderation.ModerationWorkflowApprovalVote;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL append-only approval ledger with task-row serialization and tenant-scoped idempotency. */
public final class PostgresModerationWorkflowApprovalRepository implements ModerationWorkflowApprovalRepository {
    private final DataSource dataSource;

    public PostgresModerationWorkflowApprovalRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public RecordModerationWorkflowApprovalResult recordAtomically(
            TenantId tenantId, UUID workflowTaskId, FeedbackActor approver,
            ModerationWorkflowApprovalVote vote, Instant occurredAt,
            String idempotencyKey, String requestFingerprint) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(workflowTaskId, "workflowTaskId");
        Objects.requireNonNull(approver, "approver");
        Objects.requireNonNull(vote, "vote");
        Objects.requireNonNull(occurredAt, "occurredAt");
        String key = requireKey(idempotencyKey);
        validateFingerprint(requestFingerprint);

        try (Connection c = dataSource.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                Optional<ModerationWorkflowApproval> replay =
                        findByIdempotency(c, tenantId.value(), key, requestFingerprint);
                if (replay.isPresent()) {
                    ModerationWorkflowApproval prior = replay.orElseThrow();
                    ModerationWorkflowApprovalSummary summary = summary(c, tenantId.value(), workflowTaskId);
                    if (!prior.workflowTaskId().equals(workflowTaskId))
                        throw new IllegalStateException("Approval idempotency key belongs to another Workflow task");
                    c.commit();
                    return new RecordModerationWorkflowApprovalResult(prior, summary, true);
                }

                Task task = lockTask(c, tenantId.value(), workflowTaskId);
                if (!"CREATED".equals(task.status) && !"IN_PROGRESS".equals(task.status))
                    throw new IllegalStateException("Workflow task no longer accepts human approvals");
                if (task.initiatorActorId.equals(approver.actorId()))
                    throw new SecurityException("Moderation initiator cannot approve their own execution");
                ModerationWorkflowApprovalSummary currentSummary = summary(c, tenantId.value(), workflowTaskId);
                if (currentSummary.approvalsReceived() + currentSummary.rejectionsReceived() >= 100)
                    throw new IllegalStateException("Workflow approval ledger has reached its bounded 100-vote limit");
                if (findByActor(c, tenantId.value(), task.executionId, approver).isPresent())
                    throw new IllegalStateException("This human has already voted on the moderation execution");

                ModerationWorkflowApproval approval = new ModerationWorkflowApproval(
                        UUID.randomUUID(), tenantId, task.executionId, workflowTaskId,
                        approver, vote, occurredAt);
                insertApproval(c, approval, key, requestFingerprint);
                insertOutbox(c, approval);
                ModerationWorkflowApprovalSummary summary = summary(c, tenantId.value(), workflowTaskId);
                c.commit();
                return new RecordModerationWorkflowApprovalResult(approval, summary, false);
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                if (failure instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    Optional<ModerationWorkflowApproval> raced =
                            findByIdempotency(c, tenantId.value(), key, requestFingerprint);
                    if (raced.isPresent()) {
                        ModerationWorkflowApproval prior = raced.orElseThrow();
                        ModerationWorkflowApprovalSummary summary = summary(c, tenantId.value(), workflowTaskId);
                        c.commit();
                        return new RecordModerationWorkflowApprovalResult(prior, summary, true);
                    }
                }
                throw failure;
            } finally {
                c.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to persist Workflow moderation approval", e);
        }
    }

    @Override
    public Optional<ModerationWorkflowApprovalSummary> findSummary(TenantId tenantId, UUID workflowTaskId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(workflowTaskId, "workflowTaskId");
        try (Connection c = dataSource.getConnection()) {
            return Optional.of(summary(c, tenantId.value(), workflowTaskId));
        } catch (NoTaskFound e) {
            return Optional.empty();
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to read Workflow moderation approval summary", e);
        }
    }

    @Override
    public List<ModerationWorkflowApproval> findHistory(
            TenantId tenantId, UUID workflowTaskId, int limit, int offset) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(workflowTaskId, "workflowTaskId");
        if (limit < 1 || limit > 101) throw new IllegalArgumentException("limit must be 1..101");
        if (offset < 0 || offset > 100_000) throw new IllegalArgumentException("offset must be 0..100000");
        String sql = """
                SELECT approval_id, tenant_id, execution_id, workflow_task_id,
                       approver_type, approver_id, vote, occurred_at
                  FROM feedback_moderation_workflow_approvals
                 WHERE tenant_id = ? AND workflow_task_id = ?
                 ORDER BY occurred_at DESC, approval_id DESC
                 LIMIT ? OFFSET ?
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId.value());
            s.setObject(2, workflowTaskId);
            s.setInt(3, limit);
            s.setInt(4, offset);
            try (ResultSet rows = s.executeQuery()) {
                List<ModerationWorkflowApproval> result = new ArrayList<>();
                while (rows.next()) result.add(map(rows));
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to read Workflow moderation approval history", e);
        }
    }

    private Task lockTask(Connection c, UUID tenantId, UUID taskId) throws SQLException {
        String sql = """
                SELECT t.execution_id, t.status, e.actor_id, e.required_approvals
                  FROM feedback_moderation_workflow_tasks t
                  JOIN feedback_moderation_policy_executions e
                    ON e.tenant_id = t.tenant_id AND e.execution_id = t.execution_id
                 WHERE t.tenant_id = ? AND t.workflow_task_id = ?
                 FOR UPDATE OF t
                """;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId);
            s.setObject(2, taskId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Workflow task is not registered for this tenant");
                return new Task(r.getObject("execution_id", UUID.class),
                        r.getString("status"), r.getString("actor_id"), r.getInt("required_approvals"));
            }
        }
    }

    private Optional<ModerationWorkflowApproval> findByIdempotency(
            Connection c, UUID tenantId, String key, String fingerprint) throws SQLException {
        String sql = """
                SELECT approval_id, tenant_id, execution_id, workflow_task_id,
                       approver_type, approver_id, vote, occurred_at, request_fingerprint
                  FROM feedback_moderation_workflow_approvals
                 WHERE tenant_id = ? AND idempotency_key = ?
                """;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId);
            s.setString(2, key);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) return Optional.empty();
                if (!fingerprint.equals(r.getString("request_fingerprint").trim()))
                    throw new IllegalStateException("Approval idempotency key was reused with a different request");
                return Optional.of(map(r));
            }
        }
    }

    private Optional<ModerationWorkflowApproval> findByActor(
            Connection c, UUID tenantId, UUID executionId, FeedbackActor actor) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                SELECT approval_id, tenant_id, execution_id, workflow_task_id,
                       approver_type, approver_id, vote, occurred_at
                  FROM feedback_moderation_workflow_approvals
                 WHERE tenant_id = ? AND execution_id = ?
                   AND approver_type = ? AND approver_id = ?
                """)) {
            s.setObject(1, tenantId);
            s.setObject(2, executionId);
            s.setString(3, actor.actorType());
            s.setString(4, actor.actorId());
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? Optional.of(map(r)) : Optional.empty();
            }
        }
    }

    private void insertApproval(Connection c, ModerationWorkflowApproval a, String key, String fingerprint)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_workflow_approvals
                    (approval_id, tenant_id, execution_id, workflow_task_id,
                     approver_type, approver_id, vote, occurred_at, idempotency_key, request_fingerprint)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, a.approvalId());
            s.setObject(2, a.tenantId().value());
            s.setObject(3, a.executionId());
            s.setObject(4, a.workflowTaskId());
            s.setString(5, a.approver().actorType());
            s.setString(6, a.approver().actorId());
            s.setString(7, a.vote().name());
            s.setTimestamp(8, Timestamp.from(a.occurredAt()));
            s.setString(9, key);
            s.setString(10, fingerprint);
            s.executeUpdate();
        }
    }

    private ModerationWorkflowApprovalSummary summary(Connection c, UUID tenantId, UUID taskId)
            throws SQLException {
        Task task = task(c, tenantId, taskId);
        String sql = """
                SELECT approval_id, vote
                  FROM feedback_moderation_workflow_approvals
                 WHERE tenant_id = ? AND workflow_task_id = ?
                 ORDER BY approval_id
                """;
        int approved = 0, rejected = 0;
        StringBuilder canonical = new StringBuilder();
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, tenantId);
            s.setObject(2, taskId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String id = r.getObject("approval_id", UUID.class).toString();
                    String vote = r.getString("vote");
                    canonical.append(id.length()).append(':').append(id)
                            .append(vote.length()).append(':').append(vote);
                    if ("APPROVE".equals(vote)) approved++;
                    else if ("REJECT".equals(vote)) rejected++;
                }
            }
        }
        return new ModerationWorkflowApprovalSummary(task.executionId, task.initiatorActorId,
                task.requiredApprovals, approved, rejected, sha256(canonical.toString()));
    }

    private Task task(Connection c, UUID tenantId, UUID taskId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                SELECT t.execution_id, t.status, e.actor_id, e.required_approvals
                  FROM feedback_moderation_workflow_tasks t
                  JOIN feedback_moderation_policy_executions e
                    ON e.tenant_id = t.tenant_id AND e.execution_id = t.execution_id
                 WHERE t.tenant_id = ? AND t.workflow_task_id = ?
                """)) {
            s.setObject(1, tenantId);
            s.setObject(2, taskId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) throw new NoTaskFound();
                return new Task(r.getObject("execution_id", UUID.class),
                        r.getString("status"), r.getString("actor_id"), r.getInt("required_approvals"));
            }
        }
    }

    private void insertOutbox(Connection c, ModerationWorkflowApproval a) throws SQLException {
        String payload = "{\"executionId\":\"" + a.executionId()
                + "\",\"workflowTaskId\":\"" + a.workflowTaskId()
                + "\",\"vote\":\"" + a.vote().name() + "\"}";
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_outbox
                    (event_id, tenant_id, aggregate_id, event_type, event_version, payload, occurred_at)
                VALUES (?, ?, ?, 'feedback.moderation-workflow-approval-recorded.v1', 1, ?::jsonb, ?)
                """)) {
            s.setObject(1, a.approvalId());
            s.setObject(2, a.tenantId().value());
            s.setObject(3, a.executionId());
            s.setString(4, payload);
            s.setTimestamp(5, Timestamp.from(a.occurredAt()));
            s.executeUpdate();
        }
    }

    private static ModerationWorkflowApproval map(ResultSet r) throws SQLException {
        return new ModerationWorkflowApproval(r.getObject("approval_id", UUID.class),
                TenantId.of(r.getObject("tenant_id", UUID.class)),
                r.getObject("execution_id", UUID.class), r.getObject("workflow_task_id", UUID.class),
                new FeedbackActor(r.getString("approver_type"), r.getString("approver_id")),
                ModerationWorkflowApprovalVote.valueOf(r.getString("vote")),
                r.getTimestamp("occurred_at").toInstant());
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
    private static String requireKey(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 200)
            throw new IllegalArgumentException("idempotencyKey must contain 1..200 characters");
        return value.trim();
    }
    private static void validateFingerprint(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("requestFingerprint must be lowercase SHA-256 hex");
    }
    private record Task(UUID executionId, String status, String initiatorActorId, int requiredApprovals) { }
    private static final class NoTaskFound extends RuntimeException { }
}
