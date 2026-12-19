-- M8.10: tenant-scoped policy configuration and append-only policy revision history.
CREATE TABLE feedback_moderation_policies (
    tenant_id UUID NOT NULL, policy_id UUID NOT NULL, current_version INTEGER NOT NULL,
    enabled BOOLEAN NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, policy_id),
    CONSTRAINT feedback_moderation_policy_version_ck CHECK (current_version >= 1)
);
CREATE TABLE feedback_moderation_policy_revisions (
    tenant_id UUID NOT NULL, policy_id UUID NOT NULL, version INTEGER NOT NULL,
    policy_name VARCHAR(120) NOT NULL, group_id VARCHAR(200), content_type VARCHAR(100),
    target_type VARCHAR(16) NOT NULL, enabled BOOLEAN NOT NULL,
    auto_hide_confidence_basis_points INTEGER NOT NULL, escalation_risk_threshold INTEGER NOT NULL,
    required_approvals INTEGER NOT NULL, effective_from TIMESTAMPTZ NOT NULL, effective_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, policy_id, version),
    CONSTRAINT feedback_moderation_policy_revision_fk FOREIGN KEY (tenant_id, policy_id)
        REFERENCES feedback_moderation_policies (tenant_id, policy_id),
    CONSTRAINT feedback_moderation_policy_target_ck CHECK (target_type IN ('FEEDBACK', 'COMMENT', 'REVIEW')),
    CONSTRAINT feedback_moderation_policy_confidence_ck CHECK (auto_hide_confidence_basis_points BETWEEN 0 AND 10000),
    CONSTRAINT feedback_moderation_policy_risk_ck CHECK (escalation_risk_threshold BETWEEN 0 AND 100),
    CONSTRAINT feedback_moderation_policy_approvals_ck CHECK (required_approvals BETWEEN 1 AND 5),
    CONSTRAINT feedback_moderation_policy_period_ck CHECK (effective_until IS NULL OR effective_until > effective_from)
);
CREATE INDEX feedback_moderation_policy_scope_idx ON feedback_moderation_policy_revisions
    (tenant_id, enabled, target_type, group_id, content_type, version DESC);
CREATE RULE feedback_moderation_policy_revisions_no_update AS
    ON UPDATE TO feedback_moderation_policy_revisions DO INSTEAD NOTHING;
CREATE RULE feedback_moderation_policy_revisions_no_delete AS
    ON DELETE TO feedback_moderation_policy_revisions DO INSTEAD NOTHING;
ALTER TABLE feedback_moderation_policies ADD CONSTRAINT feedback_moderation_current_revision_fk
    FOREIGN KEY (tenant_id, policy_id, current_version)
    REFERENCES feedback_moderation_policy_revisions (tenant_id, policy_id, version)
    DEFERRABLE INITIALLY DEFERRED;
