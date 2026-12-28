package tech.kayys.numou.feedback.runtime.quarkus;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tech.kayys.numou.feedback.adapter.postgres.PostgresFeedbackSurveyRepository;
import tech.kayys.numou.feedback.adapter.postgres.PostgresModerationDecisionRepository;
import tech.kayys.numou.feedback.adapter.postgres.PostgresModerationWorkflowApprovalRepository;
import tech.kayys.numou.feedback.adapter.postgres.PostgresModerationWorkflowTaskRepository;
import tech.kayys.numou.feedback.adapter.postgres.PostgresModerationPolicyRepository;
import tech.kayys.numou.feedback.adapter.postgres.PostgresModerationPolicyExecutionRepository;
import tech.kayys.numou.feedback.adapter.postgres.PostgresPublicInvitationRateLimitRepository;
import tech.kayys.numou.feedback.adapter.survey.SurveyResponseSubmissionBridge;
import tech.kayys.numou.feedback.application.command.SubmitDistributedSurveyResponseHandler;
import tech.kayys.numou.feedback.application.command.RecordModerationDecisionHandler;
import tech.kayys.numou.feedback.application.command.RecordModerationWorkflowApprovalHandler;
import tech.kayys.numou.feedback.application.handler.SynchronizeModerationWorkflowTaskHandler;
import tech.kayys.numou.feedback.application.handler.ApplyModerationWorkflowOutcomeHandler;
import tech.kayys.numou.feedback.application.command.SaveModerationPolicyHandler;
import tech.kayys.numou.feedback.application.command.EvaluateModerationPolicyHandler;
import tech.kayys.numou.feedback.application.command.ExecuteModerationPolicyHandler;
import tech.kayys.numou.feedback.application.port.DistributedSurveyResponsePort;
import tech.kayys.numou.feedback.application.port.PublicInvitationRateLimitRepository;
import tech.kayys.numou.feedback.application.port.ModerationAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationDecisionRepository;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowApprovalRepository;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowTaskRepository;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowCallbackAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationWorkflowOutcomeDecisionPolicy;
import tech.kayys.numou.feedback.application.port.ModerationHistoryAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyHistoryAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyRepository;
import tech.kayys.numou.feedback.application.port.ModerationPolicyExecutionAccessPolicy;
import tech.kayys.numou.feedback.application.port.ModerationPolicyExecutionRepository;
import tech.kayys.numou.feedback.application.port.PublicSurveyAccessPort;
import tech.kayys.numou.feedback.application.port.SurveyDistributionRepository;
import tech.kayys.numou.feedback.application.query.ResolveSurveyDistributionHandler;
import tech.kayys.numou.feedback.application.query.ListModerationHistoryHandler;
import tech.kayys.numou.feedback.application.query.GetModerationPolicyHandler;
import tech.kayys.numou.feedback.application.query.ListModerationPolicyRevisionsHandler;
import tech.kayys.numou.feedback.application.service.PublicInvitationRateLimiter;
import tech.kayys.numou.feedback.application.service.PublicSurveyInvitationService;
import tech.kayys.numou.survey.application.port.in.ResponseUseCase;
import tech.kayys.numou.survey.application.port.in.SurveyAuthoringUseCase;

import javax.sql.DataSource;
import java.time.Clock;

/**
 * Optional composition root. The host must provide Survey's application ports;
 * this module supplies Feedback's PostgreSQL and Survey bridge adapters.
 */
@ApplicationScoped
public class FeedbackPublicInvitationWiring {
    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationAccessPolicy denyModerationByDefault() {
        return (tenant, moderator, feedback, targetType, targetId, action) -> false;
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationHistoryAccessPolicy denyModerationHistoryByDefault() {
        return (tenant, moderator, feedback) -> false;
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    FeedbackModerationRequestContext unauthenticatedModerationContext() {
        return new FeedbackModerationRequestContext() {
            @Override public tech.kayys.numou.foundation.domain.tenant.TenantId tenantId() {
                throw new SecurityException("Host must provide authenticated tenant context");
            }
            @Override public String moderatorId() {
                throw new SecurityException("Host must provide authenticated moderator context");
            }
        };
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationPolicyAccessPolicy denyModerationPolicyManagementByDefault() {
        return (tenant, actor, policy) -> false;
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationPolicyHistoryAccessPolicy denyModerationPolicyReadsByDefault() {
        return (tenant, actor, policyId) -> false;
    }

    @Produces
    @ApplicationScoped
    PostgresModerationPolicyRepository moderationPolicyRepository(DataSource dataSource) {
        return new PostgresModerationPolicyRepository(dataSource);
    }

    @Produces
    @ApplicationScoped
    SaveModerationPolicyHandler saveModerationPolicyHandler(
            ModerationPolicyRepository repository, ModerationPolicyAccessPolicy access) {
        return new SaveModerationPolicyHandler(repository, access);
    }

    @Produces
    @ApplicationScoped
    GetModerationPolicyHandler getModerationPolicyHandler(
            ModerationPolicyRepository repository, ModerationPolicyHistoryAccessPolicy access) {
        return new GetModerationPolicyHandler(repository, access);
    }

    @Produces
    @ApplicationScoped
    ListModerationPolicyRevisionsHandler listModerationPolicyRevisionsHandler(
            ModerationPolicyRepository repository, ModerationPolicyHistoryAccessPolicy access) {
        return new ListModerationPolicyRevisionsHandler(repository, access);
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationPolicyExecutionAccessPolicy denyModerationPolicyExecutionByDefault() {
        return (tenant, actor, feedback, targetType, targetId) -> false;
    }

    @Produces
    @ApplicationScoped
    PostgresModerationPolicyExecutionRepository moderationPolicyExecutionRepository(DataSource dataSource) {
        return new PostgresModerationPolicyExecutionRepository(dataSource);
    }

    @Produces
    @ApplicationScoped
    EvaluateModerationPolicyHandler evaluateModerationPolicyHandler(ModerationPolicyRepository policies) {
        return new EvaluateModerationPolicyHandler(policies);
    }

    @Produces
    @ApplicationScoped
    ExecuteModerationPolicyHandler executeModerationPolicyHandler(
            EvaluateModerationPolicyHandler evaluator, ModerationPolicyRepository policies,
            ModerationPolicyExecutionRepository executions, ModerationPolicyExecutionAccessPolicy access) {
        return new ExecuteModerationPolicyHandler(evaluator, policies, executions, access);
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationWorkflowApprovalAccessPolicy denyWorkflowApprovalByDefault() {
        return (tenant, approver, task) -> false;
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationWorkflowApprovalHistoryAccessPolicy denyWorkflowApprovalHistoryByDefault() {
        return (tenant, reader, task) -> false;
    }

    @Produces
    @ApplicationScoped
    PostgresModerationWorkflowApprovalRepository moderationWorkflowApprovalRepository(DataSource dataSource) {
        return new PostgresModerationWorkflowApprovalRepository(dataSource);
    }

    @Produces
    @ApplicationScoped
    RecordModerationWorkflowApprovalHandler recordModerationWorkflowApprovalHandler(
            ModerationWorkflowApprovalAccessPolicy access, ModerationWorkflowApprovalRepository approvals) {
        return new RecordModerationWorkflowApprovalHandler(access, approvals);
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    WorkflowCallbackRequestContext unverifiedWorkflowCallbackContext() {
        return new WorkflowCallbackRequestContext() {
            @Override public tech.kayys.numou.foundation.domain.tenant.TenantId tenantId() { return null; }
            @Override public String workflowPrincipal() { return null; }
            @Override public boolean callbackVerified() { return false; }
        };
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationWorkflowCallbackAccessPolicy denyWorkflowCallbacksByDefault() {
        return (tenant, principal) -> {
            throw new SecurityException("Host must explicitly authorize the Workflow callback principal");
        };
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    ModerationWorkflowOutcomeDecisionPolicy noAutomaticWorkflowDecisionByDefault() {
        return callback -> java.util.Optional.empty();
    }

    @Produces
    @ApplicationScoped
    PostgresModerationWorkflowTaskRepository moderationWorkflowTaskRepository(DataSource dataSource) {
        return new PostgresModerationWorkflowTaskRepository(dataSource);
    }

    @Produces
    @ApplicationScoped
    SynchronizeModerationWorkflowTaskHandler synchronizeModerationWorkflowTaskHandler(
            ModerationWorkflowCallbackAccessPolicy access, ModerationWorkflowTaskRepository tasks) {
        return new SynchronizeModerationWorkflowTaskHandler(access, tasks);
    }

    @Produces
    @ApplicationScoped
    ApplyModerationWorkflowOutcomeHandler applyModerationWorkflowOutcomeHandler(
            SynchronizeModerationWorkflowTaskHandler lifecycle,
            ModerationWorkflowOutcomeDecisionPolicy outcomePolicy,
            ModerationWorkflowApprovalRepository approvals,
            RecordModerationDecisionHandler decisions) {
        return new ApplyModerationWorkflowOutcomeHandler(lifecycle, outcomePolicy, approvals, decisions);
    }

    @Produces
    @ApplicationScoped
    PostgresModerationDecisionRepository moderationDecisionRepository(DataSource dataSource) {
        return new PostgresModerationDecisionRepository(dataSource);
    }

    @Produces
    @ApplicationScoped
    RecordModerationDecisionHandler recordModerationDecisionHandler(
            ModerationDecisionRepository repository, ModerationAccessPolicy accessPolicy) {
        return new RecordModerationDecisionHandler(repository, accessPolicy);
    }

    @Produces
    @ApplicationScoped
    ListModerationHistoryHandler listModerationHistoryHandler(
            ModerationDecisionRepository repository, ModerationHistoryAccessPolicy accessPolicy) {
        return new ListModerationHistoryHandler(repository, accessPolicy);
    }

    @Produces
    @ApplicationScoped
    PostgresFeedbackSurveyRepository feedbackSurveyRepository(DataSource dataSource) {
        return new PostgresFeedbackSurveyRepository(dataSource);
    }

    @Produces
    @ApplicationScoped
    PostgresPublicInvitationRateLimitRepository publicInvitationRateLimitRepository(DataSource dataSource) {
        return new PostgresPublicInvitationRateLimitRepository(dataSource);
    }

    @Produces
    @ApplicationScoped
    SurveyResponseSubmissionBridge surveyResponseSubmissionBridge(
            ResponseUseCase responses, SurveyAuthoringUseCase surveys, Clock clock) {
        return new SurveyResponseSubmissionBridge(responses, surveys, clock);
    }

    @Produces
    @ApplicationScoped
    ResolveSurveyDistributionHandler resolveSurveyDistributionHandler(
            SurveyDistributionRepository distributions) {
        return new ResolveSurveyDistributionHandler(distributions);
    }

    @Produces
    @ApplicationScoped
    SubmitDistributedSurveyResponseHandler submitDistributedSurveyResponseHandler(
            ResolveSurveyDistributionHandler resolver, SurveyDistributionRepository distributions,
            DistributedSurveyResponsePort surveyResponses) {
        return new SubmitDistributedSurveyResponseHandler(resolver, distributions, surveyResponses);
    }

    @Produces
    @ApplicationScoped
    PublicSurveyInvitationService publicSurveyInvitationService(
            ResolveSurveyDistributionHandler resolver, PublicSurveyAccessPort survey,
            SubmitDistributedSurveyResponseHandler submissions) {
        return new PublicSurveyInvitationService(resolver, survey, submissions);
    }

    @Produces
    @ApplicationScoped
    PublicInvitationRateLimiter publicInvitationRateLimiter(
            PublicInvitationRateLimitRepository repository,
            @ConfigProperty(name = "numou.feedback.public-invitations.requests-per-minute", defaultValue = "60")
            int requestsPerMinute) {
        return new PublicInvitationRateLimiter(repository, requestsPerMinute);
    }

    @Produces
    @ApplicationScoped
    @DefaultBean
    Clock feedbackClock() {
        return Clock.systemUTC();
    }
}