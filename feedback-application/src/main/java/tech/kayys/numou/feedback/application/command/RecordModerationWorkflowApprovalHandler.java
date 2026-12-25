package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalRepository;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Authorizes a distinct human vote before any Workflow task or approval ledger lookup. */
public final class RecordModerationWorkflowApprovalHandler {
    private final ModerationWorkflowApprovalAccessPolicy access;
    private final ModerationWorkflowApprovalRepository approvals;

    public RecordModerationWorkflowApprovalHandler(
            ModerationWorkflowApprovalAccessPolicy access, ModerationWorkflowApprovalRepository approvals) {
        this.access = Objects.requireNonNull(access, "access cannot be null");
        this.approvals = Objects.requireNonNull(approvals, "approvals cannot be null");
    }

    public RecordModerationWorkflowApprovalResult handle(RecordModerationWorkflowApprovalCommand c) {
        Objects.requireNonNull(c, "command cannot be null");
        TenantId tenant = c.tenantId();
        if (!access.mayApprove(tenant, c.approver(), c.workflowTaskId()))
            throw new SecurityException("Actor is not permitted to approve this moderation Workflow task");
        String fingerprint = fingerprint(c);
        return approvals.recordAtomically(tenant, c.workflowTaskId(), c.approver(),
                c.vote(), c.occurredAt(), c.idempotencyKey(), fingerprint);
    }

    private static String fingerprint(RecordModerationWorkflowApprovalCommand c) {
        String[] values = { c.workflowTaskId().toString(), c.approver().actorType(),
                c.approver().actorId(), c.vote().name(), c.occurredAt().toString() };
        StringBuilder canonical = new StringBuilder();
        for (String value : values) canonical.append(value.length()).append(':').append(value);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
}
