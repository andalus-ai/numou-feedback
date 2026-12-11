-- M8: lifecycle commands have their own idempotency namespace; submission keys remain unchanged.
CREATE TABLE feedback_lifecycle_idempotency (
    tenant_id UUID NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL,
    feedback_id UUID NOT NULL,
    request_hash CHAR(64) NOT NULL,
    result_version INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, idempotency_key),
    CONSTRAINT feedback_lifecycle_idempotency_item_fk
        FOREIGN KEY (tenant_id, feedback_id)
        REFERENCES feedback_items (tenant_id, id)
        ON DELETE CASCADE
);

CREATE INDEX feedback_lifecycle_idempotency_item_idx
    ON feedback_lifecycle_idempotency (tenant_id, feedback_id, created_at DESC);
