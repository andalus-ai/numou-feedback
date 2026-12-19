-- M8.15: durable policy execution, idempotency and outbox hand-off.
CREATE TABLE feedback_moderation_policy_executions (
    execution_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    feedback_id UUID NOT NULL,
    target_type VARCHAR(16) NOT NULL,
    target_id VARCHAR(200) NOT NULL,
    actor_id VARCHAR(200) NOT NULL,
    policy_id UUID NOT NULL,
    policy_version INTEGER NOT NULL,
    disposition VARCHAR(24) NOT NULL,
    risk_score INTEGER NOT NULL,
    confidence_basis_points INTEGER NOT NULL,
    required_approvals INTEGER NOT NULL,
    expected_resource_version BIGINT NOT NULL,
    resulting_resource_version BIGINT NOT NULL,
    evaluated_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT feedback_policy_execution_target_ck CHECK (target_type IN ('FEEDBACK', 'COMMENT', 'REVIEW')),
    CONSTRAINT feedback_policy_execution_target_id_ck CHECK (length(trim(target_id)) BETWEEN 1 AND 200),
    CONSTRAINT feedback_policy_execution_actor_id_ck CHECK (length(trim(actor_id)) BETWEEN 1 AND 200),
    CONSTRAINT feedback_policy_execution_policy_version_ck CHECK (policy_version >= 1),
    CONSTRAINT feedback_policy_execution_disposition_ck CHECK (disposition IN ('AUTO_HIDE', 'ESCALATE', 'MANUAL_REVIEW')),
    CONSTRAINT feedback_policy_execution_score_ck CHECK (risk_score BETWEEN 0 AND 100 AND confidence_basis_points BETWEEN 0 AND 10000),
    CONSTRAINT feedback_policy_execution_approvals_ck CHECK (required_approvals BETWEEN 1 AND 5),
    CONSTRAINT feedback_policy_execution_version_ck CHECK (
        expected_resource_version >= 0 AND (
            (disposition = 'AUTO_HIDE' AND resulting_resource_version = expected_resource_version + 1)
            OR (disposition IN ('ESCALATE', 'MANUAL_REVIEW') AND resulting_resource_version = expected_resource_version)
        )),
    CONSTRAINT feedback_policy_execution_tenant_id_uq UNIQUE (tenant_id, execution_id),
    CONSTRAINT feedback_policy_execution_feedback_fk FOREIGN KEY (tenant_id, feedback_id)
        REFERENCES feedback_items (tenant_id, id),
    CONSTRAINT feedback_policy_execution_policy_fk FOREIGN KEY (tenant_id, policy_id, policy_version)
        REFERENCES feedback_moderation_policy_revisions (tenant_id, policy_id, version)
);
CREATE INDEX feedback_policy_execution_history_idx
    ON feedback_moderation_policy_executions (tenant_id, feedback_id, created_at DESC, execution_id DESC);
CREATE RULE feedback_policy_executions_no_update AS
    ON UPDATE TO feedback_moderation_policy_executions DO INSTEAD NOTHING;
CREATE RULE feedback_policy_executions_no_delete AS
    ON DELETE TO feedback_moderation_policy_executions DO INSTEAD NOTHING;

CREATE TABLE feedback_moderation_policy_execution_idempotency (
    tenant_id UUID NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    execution_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, idempotency_key),
    CONSTRAINT feedback_policy_execution_idempotency_key_ck
        CHECK (length(trim(idempotency_key)) BETWEEN 1 AND 200),
    CONSTRAINT feedback_policy_execution_idempotency_fingerprint_ck
        CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT feedback_policy_execution_idempotency_fk
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES feedback_moderation_policy_executions (tenant_id, execution_id)
        DEFERRABLE INITIALLY DEFERRED
);
