package tech.kayys.numou.feedback.domain.moderation;

/** Lifecycle states reported by the Workflow capability. Terminal states never reopen. */
public enum WorkflowTaskStatus {
    CREATED, IN_PROGRESS, APPROVED, REJECTED, CANCELLED, FAILED;

    public boolean terminal() {
        return this == APPROVED || this == REJECTED || this == CANCELLED || this == FAILED;
    }

    public boolean canTransitionTo(WorkflowTaskStatus next) {
        if (next == null || terminal()) return false;
        if (this == next) return this == CREATED;
        return switch (this) {
            case CREATED -> next == IN_PROGRESS || next.terminal();
            case IN_PROGRESS -> next.terminal();
            case APPROVED, REJECTED, CANCELLED, FAILED -> false;
        };
    }
}
