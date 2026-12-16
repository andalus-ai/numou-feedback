-- M8.7: append-only moderation audit and versioned target moderation state.
ALTER TABLE feedback_items
    ADD COLUMN moderation_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN moderation_spam_flagged BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN moderation_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT feedback_items_moderation_version_ck CHECK (moderation_version >= 0);

ALTER TABLE feedback_comments
    ADD COLUMN moderation_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN moderation_spam_flagged BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN moderation_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT feedback_comments_moderation_version_ck CHECK (moderation_version >= 0);

ALTER TABLE feedback_reviews
    ADD COLUMN moderation_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN moderation_spam_flagged BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN moderation_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT feedback_reviews_moderation_version_ck CHECK (moderation_version >= 0);

CREATE TABLE feedback_moderation_decisions (
    decision_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    feedback_id UUID NOT NULL,
    target_type VARCHAR(16) NOT NULL,
    target_id VARCHAR(200) NOT NULL,
    action VARCHAR(32) NOT NULL,
    reason_code VARCHAR(48) NOT NULL,
    moderator_type VARCHAR(32) NOT NULL,
    moderator_id VARCHAR(200) NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,
    expected_resource_version BIGINT NOT NULL,
    resulting_resource_version BIGINT NOT NULL,
    CONSTRAINT feedback_moderation_target_type_ck
        CHECK (target_type IN ('FEEDBACK', 'COMMENT', 'REVIEW')),
    CONSTRAINT feedback_moderation_action_ck
        CHECK (action IN ('HIDE_CONTENT', 'RESTORE_CONTENT', 'MARK_AS_SPAM', 'CLEAR_SPAM_FLAG')),
    CONSTRAINT feedback_moderation_version_ck
        CHECK (expected_resource_version >= 0 AND resulting_resource_version = expected_resource_version + 1),
    CONSTRAINT feedback_moderation_tenant_decision_uq UNIQUE (tenant_id, decision_id),
    CONSTRAINT feedback_moderation_feedback_fk
        FOREIGN KEY (tenant_id, feedback_id)
        REFERENCES feedback_items (tenant_id, id)
);

CREATE TABLE feedback_moderation_idempotency (
    tenant_id UUID NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    decision_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, idempotency_key),
    CONSTRAINT feedback_moderation_idempotency_decision_fk
        FOREIGN KEY (tenant_id, decision_id)
        REFERENCES feedback_moderation_decisions (tenant_id, decision_id)
);

CREATE INDEX feedback_moderation_history_idx
    ON feedback_moderation_decisions (tenant_id, feedback_id, decided_at DESC, decision_id DESC);
CREATE INDEX feedback_moderation_target_idx
    ON feedback_moderation_decisions (tenant_id, target_type, target_id, decided_at DESC);

-- Audit history must never be edited or deleted. Corrections are new decisions.
CREATE FUNCTION reject_feedback_moderation_history_mutation()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'feedback moderation decisions are append-only';
END;
$$;

CREATE TRIGGER feedback_moderation_decisions_append_only
    BEFORE UPDATE OR DELETE ON feedback_moderation_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_feedback_moderation_history_mutation();
