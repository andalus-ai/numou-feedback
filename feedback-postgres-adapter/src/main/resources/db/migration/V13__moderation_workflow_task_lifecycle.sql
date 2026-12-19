-- M8.17: Workflow task correlation and append-only lifecycle callback receipt.
CREATE TABLE feedback_moderation_workflow_tasks (
    tenant_id UUID NOT NULL,
    execution_id UUID NOT NULL,
    source_event_id UUID NOT NULL,
    workflow_task_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    workflow_version BIGINT NOT NULL DEFAULT 1,
    accepted_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (tenant_id, execution_id),
    CONSTRAINT feedback_moderation_workflow_task_id_uq UNIQUE (tenant_id, workflow_task_id),
    CONSTRAINT feedback_moderation_workflow_task_execution_fk
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES feedback_moderation_policy_executions (tenant_id, execution_id),
    CONSTRAINT feedback_moderation_workflow_task_status_ck
        CHECK (status IN ('CREATED', 'IN_PROGRESS', 'APPROVED', 'REJECTED', 'CANCELLED', 'FAILED')),
    CONSTRAINT feedback_moderation_workflow_task_version_ck CHECK (workflow_version >= 1)
);
CREATE INDEX feedback_moderation_workflow_tasks_updated_idx
    ON feedback_moderation_workflow_tasks (tenant_id, updated_at DESC, execution_id);

CREATE TABLE feedback_moderation_workflow_callbacks (
    tenant_id UUID NOT NULL,
    callback_event_id UUID NOT NULL,
    workflow_task_id UUID NOT NULL,
    workflow_version BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    outcome VARCHAR(12) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, callback_event_id),
    CONSTRAINT feedback_moderation_workflow_callback_task_fk
        FOREIGN KEY (tenant_id, workflow_task_id)
        REFERENCES feedback_moderation_workflow_tasks (tenant_id, workflow_task_id),
    CONSTRAINT feedback_moderation_workflow_callback_status_ck
        CHECK (status IN ('CREATED', 'IN_PROGRESS', 'APPROVED', 'REJECTED', 'CANCELLED', 'FAILED')),
    CONSTRAINT feedback_moderation_workflow_callback_version_ck CHECK (workflow_version >= 1),
    CONSTRAINT feedback_moderation_workflow_callback_fingerprint_ck
        CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT feedback_moderation_workflow_callback_outcome_ck
        CHECK (outcome IN ('APPLIED', 'STALE'))
);
CREATE INDEX feedback_moderation_workflow_callbacks_task_idx
    ON feedback_moderation_workflow_callbacks (tenant_id, workflow_task_id, workflow_version DESC);
CREATE RULE feedback_moderation_workflow_callbacks_no_update AS
    ON UPDATE TO feedback_moderation_workflow_callbacks DO INSTEAD NOTHING;
CREATE RULE feedback_moderation_workflow_callbacks_no_delete AS
    ON DELETE TO feedback_moderation_workflow_callbacks DO INSTEAD NOTHING;
