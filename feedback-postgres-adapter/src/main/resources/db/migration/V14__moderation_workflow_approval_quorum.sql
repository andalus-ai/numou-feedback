-- M8.19: immutable, distinct-human Workflow approval ledger and decision provenance.
CREATE TABLE feedback_moderation_workflow_approvals (
    approval_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    execution_id UUID NOT NULL,
    workflow_task_id UUID NOT NULL,
    approver_type VARCHAR(32) NOT NULL,
    approver_id VARCHAR(200) NOT NULL,
    vote VARCHAR(8) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT feedback_workflow_approval_execution_fk
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES feedback_moderation_policy_executions (tenant_id, execution_id),
    CONSTRAINT feedback_workflow_approval_task_fk
        FOREIGN KEY (tenant_id, workflow_task_id)
        REFERENCES feedback_moderation_workflow_tasks (tenant_id, workflow_task_id),
    CONSTRAINT feedback_workflow_approval_approver_type_ck
        CHECK (approver_type ~ '^[a-z][a-z0-9._-]{1,31}$'),
    CONSTRAINT feedback_workflow_approval_approver_id_ck
        CHECK (length(trim(approver_id)) BETWEEN 1 AND 200),
    CONSTRAINT feedback_workflow_approval_vote_ck CHECK (vote IN ('APPROVE', 'REJECT')),
    CONSTRAINT feedback_workflow_approval_key_ck CHECK (length(trim(idempotency_key)) BETWEEN 1 AND 200),
    CONSTRAINT feedback_workflow_approval_fingerprint_ck CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT feedback_workflow_approval_distinct_actor_uq
        UNIQUE (tenant_id, execution_id, approver_type, approver_id),
    CONSTRAINT feedback_workflow_approval_idempotency_uq UNIQUE (tenant_id, idempotency_key)
);
CREATE INDEX feedback_workflow_approval_history_idx
    ON feedback_moderation_workflow_approvals (tenant_id, workflow_task_id, occurred_at, approval_id);
CREATE RULE feedback_workflow_approvals_no_update AS
    ON UPDATE TO feedback_moderation_workflow_approvals DO INSTEAD NOTHING;
CREATE RULE feedback_workflow_approvals_no_delete AS
    ON DELETE TO feedback_moderation_workflow_approvals DO INSTEAD NOTHING;

ALTER TABLE feedback_moderation_decisions
    ADD COLUMN workflow_execution_id UUID,
    ADD COLUMN approvals_received INTEGER,
    ADD COLUMN rejections_received INTEGER,
    ADD COLUMN approvals_required INTEGER,
    ADD COLUMN approval_set_fingerprint CHAR(64),
    ADD CONSTRAINT feedback_moderation_decision_workflow_execution_fk
        FOREIGN KEY (tenant_id, workflow_execution_id)
        REFERENCES feedback_moderation_policy_executions (tenant_id, execution_id),
    ADD CONSTRAINT feedback_moderation_decision_workflow_provenance_ck CHECK (
        (workflow_execution_id IS NULL AND approvals_received IS NULL AND rejections_received IS NULL
            AND approvals_required IS NULL AND approval_set_fingerprint IS NULL)
        OR
        (workflow_execution_id IS NOT NULL AND approvals_received BETWEEN 0 AND 100
            AND approvals_received IS NOT NULL AND rejections_received IS NOT NULL
            AND rejections_received BETWEEN 0 AND 100
            AND approvals_required IS NOT NULL AND approval_set_fingerprint IS NOT NULL AND approvals_required BETWEEN 1 AND 5
            AND approval_set_fingerprint ~ '^[0-9a-f]{64}$')
    );
