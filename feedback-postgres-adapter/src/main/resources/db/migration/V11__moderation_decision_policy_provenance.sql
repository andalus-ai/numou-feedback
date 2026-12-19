-- M8.12: retain exact policy evaluation provenance on immutable moderation decisions.
ALTER TABLE feedback_moderation_decisions
    ADD COLUMN policy_id UUID,
    ADD COLUMN policy_version INTEGER,
    ADD COLUMN policy_disposition VARCHAR(24),
    ADD COLUMN policy_risk_score INTEGER,
    ADD COLUMN policy_confidence_basis_points INTEGER,
    ADD CONSTRAINT feedback_moderation_policy_provenance_complete_ck CHECK (
        (policy_id IS NULL AND policy_version IS NULL AND policy_disposition IS NULL
            AND policy_risk_score IS NULL AND policy_confidence_basis_points IS NULL)
        OR
        (policy_id IS NOT NULL AND policy_version IS NOT NULL AND policy_disposition IS NOT NULL
            AND policy_risk_score IS NOT NULL AND policy_confidence_basis_points IS NOT NULL)
    ),
    ADD CONSTRAINT feedback_moderation_policy_version_ck CHECK (policy_version IS NULL OR policy_version >= 1),
    ADD CONSTRAINT feedback_moderation_policy_disposition_ck CHECK (
        policy_disposition IS NULL OR policy_disposition IN ('NO_MATCH', 'AUTO_HIDE', 'ESCALATE', 'MANUAL_REVIEW')),
    ADD CONSTRAINT feedback_moderation_policy_risk_score_ck CHECK (
        policy_risk_score IS NULL OR policy_risk_score BETWEEN 0 AND 100),
    ADD CONSTRAINT feedback_moderation_policy_confidence_score_ck CHECK (
        policy_confidence_basis_points IS NULL OR policy_confidence_basis_points BETWEEN 0 AND 10000),
    ADD CONSTRAINT feedback_moderation_decision_policy_revision_fk
        FOREIGN KEY (tenant_id, policy_id, policy_version)
        REFERENCES feedback_moderation_policy_revisions (tenant_id, policy_id, version);
CREATE INDEX feedback_moderation_decision_policy_idx
    ON feedback_moderation_decisions (tenant_id, policy_id, policy_version)
    WHERE policy_id IS NOT NULL;
