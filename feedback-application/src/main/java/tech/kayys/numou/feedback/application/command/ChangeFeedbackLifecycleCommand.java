package tech.kayys.numou.feedback.application.command;

import tech.kayys.numou.feedback.domain.FeedbackId;
import tech.kayys.numou.feedback.domain.FeedbackPriority;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.time.Instant;

public record ChangeFeedbackLifecycleCommand(
        TenantId tenantId,
        String actorId,
        FeedbackId feedbackId,
        FeedbackLifecycleAction action,
        FeedbackPriority priority,
        String idempotencyKey,
        Instant occurredAt) {}
