package tech.kayys.numou.feedback.adapter.postgres;

import tech.kayys.numou.feedback.application.command.ModerationWorkflowTaskSyncResult;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowTaskRepository;
import tech.kayys.numou.feedback.domain.moderation.WorkflowTaskStatus;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Tenant-fenced Workflow task correlation and callback synchronization. */
public final class PostgresModerationWorkflowTaskRepository implements ModerationWorkflowTaskRepository {
    private final DataSource dataSource;

    public PostgresModerationWorkflowTaskRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource cannot be null");
    }

    @Override
    public void registerAcceptedTask(TenantId tenantId, UUID executionId, UUID sourceEventId,
            UUID workflowTaskId, Instant acceptedAt) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(executionId, "executionId");
        Objects.requireNonNull(sourceEventId, "sourceEventId");
        Objects.requireNonNull(workflowTaskId, "workflowTaskId");
        Objects.requireNonNull(acceptedAt, "acceptedAt");
        try (Connection c = dataSource.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement s = c.prepareStatement("""
                        INSERT INTO feedback_moderation_workflow_tasks
                            (tenant_id, execution_id, source_event_id, workflow_task_id, status,
                             workflow_version, accepted_at, updated_at)
                        VALUES (?, ?, ?, ?, 'CREATED', 0, ?, ?)
                        ON CONFLICT (tenant_id, execution_id) DO NOTHING
                        """)) {
                    s.setObject(1, tenantId.value());
                    s.setObject(2, executionId);
                    s.setObject(3, sourceEventId);
                    s.setObject(4, workflowTaskId);
                    s.setTimestamp(5, Timestamp.from(acceptedAt));
                    s.setTimestamp(6, Timestamp.from(acceptedAt));
                    s.executeUpdate();
                }
                try (PreparedStatement s = c.prepareStatement("""
                        SELECT source_event_id, workflow_task_id
                          FROM feedback_moderation_workflow_tasks
                         WHERE tenant_id = ? AND execution_id = ?
                         FOR UPDATE
                        """)) {
                    s.setObject(1, tenantId.value());
                    s.setObject(2, executionId);
                    try (ResultSet r = s.executeQuery()) {
                        if (!r.next() || !sourceEventId.equals(r.getObject("source_event_id", UUID.class))
                                || !workflowTaskId.equals(r.getObject("workflow_task_id", UUID.class))) {
                            throw new IllegalStateException("Workflow task correlation conflicts with existing execution");
                        }
                    }
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to register accepted Workflow task", e);
        }
    }

    @Override
    public ModerationWorkflowTaskSyncResult applyCallback(TenantId tenantId, UUID workflowTaskId,
            UUID callbackEventId, long workflowVersion, WorkflowTaskStatus status,
            Instant occurredAt, String requestFingerprint) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(workflowTaskId, "workflowTaskId");
        Objects.requireNonNull(callbackEventId, "callbackEventId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (workflowVersion < 1) throw new IllegalArgumentException("workflowVersion must be positive");
        if (requestFingerprint == null || !requestFingerprint.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("requestFingerprint must be lowercase SHA-256 hex");

        try (Connection c = dataSource.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                lockCallbackIdentity(c, tenantId.value(), callbackEventId);
                Optional<ModerationWorkflowTaskSyncResult> replay =
                        findCallback(c, tenantId.value(), callbackEventId, requestFingerprint);
                if (replay.isPresent()) {
                    c.commit();
                    return replay.get();
                }

                Task current = lockTask(c, tenantId.value(), workflowTaskId);
                boolean stale = workflowVersion <= current.version;
                if (!stale && !current.status.canTransitionTo(status)) {
                    throw new IllegalStateException("Invalid Workflow task lifecycle transition");
                }
                String outcome = stale ? "STALE" : "APPLIED";
                insertCallback(c, tenantId.value(), callbackEventId, workflowTaskId,
                        workflowVersion, status, requestFingerprint, outcome, occurredAt);

                // Result describes the callback version/status; Outcome tells whether it advanced the projection.
                WorkflowTaskStatus resultingStatus = status;
                long resultingVersion = workflowVersion;
                if (!stale) {
                    updateTask(c, tenantId.value(), workflowTaskId, current.version, workflowVersion, status, occurredAt);
                    insertStatusOutbox(c, tenantId.value(), current.executionId, callbackEventId,
                            workflowTaskId, workflowVersion, status, occurredAt);
                }
                c.commit();
                return new ModerationWorkflowTaskSyncResult(workflowTaskId, resultingStatus,
                        resultingVersion, stale ? ModerationWorkflowTaskSyncResult.Outcome.STALE
                                : ModerationWorkflowTaskSyncResult.Outcome.APPLIED);
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            throw new FeedbackPersistenceException("Unable to synchronize Workflow task lifecycle", e);
        }
    }

    private void lockCallbackIdentity(Connection c, UUID tenantId, UUID callbackEventId) throws SQLException {
        // Serialize concurrent deliveries of the same tenant-scoped callback ID, even if a
        // malicious/replayed request names a different task and would otherwise lock another row.
        try (PreparedStatement s = c.prepareStatement(
                "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
            s.setString(1, tenantId + ":" + callbackEventId);
            s.execute();
        }
    }

    private Optional<ModerationWorkflowTaskSyncResult> findCallback(Connection c, UUID tenantId,
            UUID callbackEventId, String fingerprint) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                SELECT workflow_task_id, workflow_version, status, request_fingerprint, outcome
                  FROM feedback_moderation_workflow_callbacks
                 WHERE tenant_id = ? AND callback_event_id = ?
                """)) {
            s.setObject(1, tenantId);
            s.setObject(2, callbackEventId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) return Optional.empty();
                if (!fingerprint.equals(r.getString("request_fingerprint").trim()))
                    throw new IllegalStateException("Workflow callback event ID was reused with a different payload");
                WorkflowTaskStatus status = WorkflowTaskStatus.valueOf(r.getString("status"));
                var outcome = "STALE".equals(r.getString("outcome"))
                        ? ModerationWorkflowTaskSyncResult.Outcome.STALE
                        : ModerationWorkflowTaskSyncResult.Outcome.REPLAYED;
                return Optional.of(new ModerationWorkflowTaskSyncResult(
                        r.getObject("workflow_task_id", UUID.class), status,
                        r.getLong("workflow_version"), outcome));
            }
        }
    }

    private Task lockTask(Connection c, UUID tenantId, UUID workflowTaskId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                SELECT execution_id, status, workflow_version
                  FROM feedback_moderation_workflow_tasks
                 WHERE tenant_id = ? AND workflow_task_id = ?
                 FOR UPDATE
                """)) {
            s.setObject(1, tenantId);
            s.setObject(2, workflowTaskId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Workflow task is not registered for this tenant");
                return new Task(r.getObject("execution_id", UUID.class),
                        WorkflowTaskStatus.valueOf(r.getString("status")), r.getLong("workflow_version"));
            }
        }
    }

    private void insertCallback(Connection c, UUID tenantId, UUID callbackEventId, UUID taskId,
            long version, WorkflowTaskStatus status, String fingerprint, String outcome, Instant occurredAt)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_moderation_workflow_callbacks
                    (tenant_id, callback_event_id, workflow_task_id, workflow_version, status,
                     request_fingerprint, outcome, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, tenantId);
            s.setObject(2, callbackEventId);
            s.setObject(3, taskId);
            s.setLong(4, version);
            s.setString(5, status.name());
            s.setString(6, fingerprint);
            s.setString(7, outcome);
            s.setTimestamp(8, Timestamp.from(occurredAt));
            s.executeUpdate();
        }
    }

    private void updateTask(Connection c, UUID tenantId, UUID taskId, long expectedVersion,
            long nextVersion, WorkflowTaskStatus status, Instant at) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                UPDATE feedback_moderation_workflow_tasks
                   SET status = ?, workflow_version = ?, updated_at = ?
                 WHERE tenant_id = ? AND workflow_task_id = ? AND workflow_version = ?
                """)) {
            s.setString(1, status.name());
            s.setLong(2, nextVersion);
            s.setTimestamp(3, Timestamp.from(at));
            s.setObject(4, tenantId);
            s.setObject(5, taskId);
            s.setLong(6, expectedVersion);
            if (s.executeUpdate() != 1) throw new IllegalStateException("Workflow task version changed concurrently");
        }
    }

    private void insertStatusOutbox(Connection c, UUID tenantId, UUID executionId, UUID callbackEventId,
            UUID workflowTaskId, long version, WorkflowTaskStatus status, Instant occurredAt) throws SQLException {
        String payload = "{\"executionId\":\"" + executionId + "\",\"workflowTaskId\":\""
                + workflowTaskId + "\",\"status\":\"" + status.name()
                + "\",\"workflowVersion\":" + version + "}";
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO feedback_outbox
                    (event_id, tenant_id, aggregate_id, event_type, event_version, payload, occurred_at)
                VALUES (?, ?, ?, 'feedback.moderation-workflow-status-changed.v1', 1, ?::jsonb, ?)
                """)) {
            s.setObject(1, callbackEventId);
            s.setObject(2, tenantId);
            s.setObject(3, executionId);
            s.setString(4, payload);
            s.setTimestamp(5, Timestamp.from(occurredAt));
            s.executeUpdate();
        }
    }

    private record Task(UUID executionId, WorkflowTaskStatus status, long version) { }
}
