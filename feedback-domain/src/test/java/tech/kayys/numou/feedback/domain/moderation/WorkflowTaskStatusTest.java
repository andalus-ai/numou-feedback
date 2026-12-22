package tech.kayys.numou.feedback.domain.moderation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkflowTaskStatusTest {
    @Test void allowsOnlyForwardTransitionsAndNeverReopensTerminalTasks() {
        assertTrue(WorkflowTaskStatus.CREATED.canTransitionTo(WorkflowTaskStatus.CREATED));
        assertTrue(WorkflowTaskStatus.CREATED.canTransitionTo(WorkflowTaskStatus.IN_PROGRESS));
        assertTrue(WorkflowTaskStatus.CREATED.canTransitionTo(WorkflowTaskStatus.APPROVED));
        assertTrue(WorkflowTaskStatus.IN_PROGRESS.canTransitionTo(WorkflowTaskStatus.REJECTED));
        assertFalse(WorkflowTaskStatus.IN_PROGRESS.canTransitionTo(WorkflowTaskStatus.IN_PROGRESS));
        assertFalse(WorkflowTaskStatus.APPROVED.canTransitionTo(WorkflowTaskStatus.IN_PROGRESS));
        assertFalse(WorkflowTaskStatus.CANCELLED.canTransitionTo(WorkflowTaskStatus.APPROVED));
    }
}
