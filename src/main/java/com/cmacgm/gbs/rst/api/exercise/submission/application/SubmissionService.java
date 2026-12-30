package com.cmacgm.gbs.rst.api.exercise.submission.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditActorView;
import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.exercise.application.ExerciseAccess;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseSharedKpiLine;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseToolkitSnapshot;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.ScenarioOfficialReadiness;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.ScenarioService;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.Scenario;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.DailyMonthlyVolumeMath;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.TmsRatioMath;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseVolumeDailyInputRepository;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseVolumeMonthlyInputRepository;
import com.cmacgm.gbs.rst.api.exercise.cycletime.application.TmsRatioCalculator;
import com.cmacgm.gbs.rst.api.exercise.cycletime.persistence.CycleTimeBaselineRepository;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ForecastRunRepository;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ScenarioRepository;
import com.cmacgm.gbs.rst.api.exercise.submission.domain.ValidationResult;
import com.cmacgm.gbs.rst.api.exercise.submission.domain.ValidationRule;
import com.cmacgm.gbs.rst.api.exercise.submission.persistence.ValidationResultRepository;
import com.cmacgm.gbs.rst.api.exercise.submission.api.dto.SubmitPreviewView;
import com.cmacgm.gbs.rst.api.exercise.submission.api.dto.SubmitRequest;
import com.cmacgm.gbs.rst.api.exercise.submission.api.dto.SubmittedDetailsView;
import com.cmacgm.gbs.rst.api.exercise.submission.api.dto.ValidationFinding;
import com.cmacgm.gbs.rst.api.workflow.domain.SubmissionScope;
import com.cmacgm.gbs.rst.api.timesheet.api.dto.TimesheetAlignmentView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetAlignment;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.workflow.api.dto.ActionView;
import com.cmacgm.gbs.rst.api.workflow.api.dto.ScopeView;
import com.cmacgm.gbs.rst.api.workflow.api.dto.StepView;
import com.cmacgm.gbs.rst.api.workflow.application.WorkflowRouter;
import com.cmacgm.gbs.rst.api.workflow.application.WorkflowViews;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ApprovalWorkspaceView;
import com.cmacgm.gbs.rst.api.workflow.approval.application.ApprovalActorResolver;
import com.cmacgm.gbs.rst.api.workflow.approval.application.ApprovalWorkspaceAssembler;
import com.cmacgm.gbs.rst.api.workflow.domain.ExerciseLifecycle;
import com.cmacgm.gbs.rst.api.mail.application.MailNotificationService;
import com.cmacgm.gbs.rst.api.security.Handler;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessInstance;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessTask;
import com.cmacgm.gbs.rst.api.workflow.domain.TaskNode;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Submit preview, Submit atomic transaction, and Submitted Details read model.
 */
@Service
public class SubmissionService {

    private final ExerciseAccess exercises;
    private final RstExerciseRepository exerciseRepository;
    private final ScenarioService scenarioService;
    private final ScenarioOfficialReadiness officialReadiness;
    private final ValidationResultRepository validations;
    private final ScenarioRepository scenarios;
    private final ExerciseVolumeMonthlyInputRepository monthlyVolumes;
    private final ExerciseVolumeDailyInputRepository dailyVolumes;
    private final ForecastRunRepository forecastRuns;
    private final CycleTimeBaselineRepository cycleTimeBaselines;
    private final TmsRatioCalculator tmsRatioCalculator;
    private final ProcessInstanceRepository workflows;
    private final WorkflowRouter workflowRouter;
    private final WorkflowViews workflowViews;
    private final ApprovalWorkspaceAssembler workspaceAssembler;
    private final WorkforceRead workforce;
    private final MailNotificationService mail;
    private final AuditRecorder audits;
    private final ApprovalActorResolver actors;
    private final Clock clock;
    private final EntityManager entityManager;

    /**
     * Creates the Submission service.
     */
    public SubmissionService(
            ExerciseAccess exercises,
            RstExerciseRepository exerciseRepository,
            ScenarioService scenarioService,
            ScenarioOfficialReadiness officialReadiness,
            ValidationResultRepository validations,
            ScenarioRepository scenarios,
            ExerciseVolumeMonthlyInputRepository monthlyVolumes,
            ExerciseVolumeDailyInputRepository dailyVolumes,
            ForecastRunRepository forecastRuns,
            CycleTimeBaselineRepository cycleTimeBaselines,
            TmsRatioCalculator tmsRatioCalculator,
            ProcessInstanceRepository workflows,
            WorkflowRouter workflowRouter,
            WorkflowViews workflowViews,
            ApprovalWorkspaceAssembler workspaceAssembler,
            WorkforceRead workforce,
            MailNotificationService mail,
            AuditRecorder audits,
            ApprovalActorResolver actors,
            Clock clock,
            EntityManager entityManager) {
        this.exercises = exercises;
        this.exerciseRepository = exerciseRepository;
        this.scenarioService = scenarioService;
        this.officialReadiness = officialReadiness;
        this.validations = validations;
        this.scenarios = scenarios;
        this.monthlyVolumes = monthlyVolumes;
        this.dailyVolumes = dailyVolumes;
        this.forecastRuns = forecastRuns;
        this.cycleTimeBaselines = cycleTimeBaselines;
        this.tmsRatioCalculator = tmsRatioCalculator;
        this.workflows = workflows;
        this.workflowRouter = workflowRouter;
        this.workflowViews = workflowViews;
        this.workspaceAssembler = workspaceAssembler;
        this.workforce = workforce;
        this.mail = mail;
        this.audits = audits;
        this.actors = actors;
        this.clock = clock;
        this.entityManager = entityManager;
    }

    /**
     * Runs submit-stage validations without writing findings or mutating workflow state.
     */
    @Transactional(readOnly = true)
    public SubmitPreviewView submitPreview(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        if (!ExerciseLifecycle.canSubmit(
                exercise.hasOfficialScenario(), processOf(exercise.getId()))) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "exercise-not-submittable",
                    "Exercise must have an Official Scenario and be editable to submit.");
        }
        UUID scenarioId = requireOfficialPackage(exercise);
        List<ValidationFinding> findings = evaluateFindings(exercise, ownerCcgid).stream()
                .map(SubmissionService::toFinding)
                .toList();
        TimesheetAlignmentView alignment = align(exercise);
        WorkflowRouter.RoutedStep manager = managerHop(exercise);
        AuditActorView nextHandler = manager == null
                ? null
                : actors.forPosition(manager.positionId(), manager.assigneeCcgid(), Map.of());
        return new SubmitPreviewView(
                scenarioId,
                findings,
                remarksRequired(findings),
                submitBlocked(findings),
                alignment,
                "Manager Review",
                manager == null ? null : manager.positionId(),
                nextHandler != null ? nextHandler.displayName() : (manager == null ? null : manager.occupantName()),
                manager == null ? null : manager.assigneeCcgid(),
                nextHandler);
    }

    /**
     * Submits as the current principal (records a delegate when acting).
     *
     * <p>Position coverage leaves the signed-in user on {@code principal.ccgid()}.
     * The Exercise owner is the covered occupant, which is the handler subject.
     *
     * @param principal caller
     * @param exerciseId Exercise id
     * @param request payload
     * @return submitted details
     */
    @Transactional
    public SubmittedDetailsView submit(RstPrincipal principal, UUID exerciseId, SubmitRequest request) {
        Handler handler = actors.handlerFor(principal);
        return submit(submitOwner(principal, handler), exerciseId, request, handler);
    }

    /**
     * Person whose Exercise this submit must load. A covered position's occupant
     * owns the Exercise; otherwise the caller does.
     *
     * @param principal caller
     * @param handler subject and optional delegate
     * @return owner CCGID
     */
    static String submitOwner(RstPrincipal principal, Handler handler) {
        if (handler != null && handler.subjectCcgid() != null && !handler.subjectCcgid().isBlank()) {
            return handler.subjectCcgid();
        }
        return principal.ccgid();
    }

    /**
     * Submits the Official Scenario into Manager approval.
     *
     * <p>First submit creates the workflow; after Return the same
     * instance is reopened at Manager step 1.
     */
    @Transactional
    public SubmittedDetailsView submit(String ownerCcgid, UUID exerciseId, SubmitRequest request) {
        return submit(ownerCcgid, exerciseId, request, Handler.self(ownerCcgid, ownerCcgid));
    }

    private SubmittedDetailsView submit(
            String ownerCcgid, UUID exerciseId, SubmitRequest request, Handler handler) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        entityManager.createNativeQuery("select id from rst_exercise where id = :id for update")
                .setParameter("id", exerciseId)
                .getSingleResult();
        entityManager.refresh(exercise);
        ProcessInstance held = workflows.findByExerciseId(exerciseId).orElse(null);
        if (held != null && !held.isResubmittable()) {
            return submittedDetails(ownerCcgid, exerciseId);
        }
        if (!ExerciseLifecycle.canSubmit(exercise.hasOfficialScenario(), held)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "exercise-not-submittable",
                    "Exercise must have an Official Scenario and be editable to submit.");
        }
        requireOfficialPackage(exercise);
        Instant now = clock.instant();
        UUID requestId = request.requestId() == null ? UUID.randomUUID() : request.requestId();
        List<ValidationResult> evaluated = evaluateFindings(exercise, ownerCcgid);
        List<ValidationFinding> findings = evaluated.stream()
                .map(SubmissionService::toFinding)
                .toList();
        if (submitBlocked(findings)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "validation-blocks-submit",
                    "SEVERE validation failures must be resolved before Submit.");
        }
        if (remarksRequired(findings) && (request.remarks() == null || request.remarks().isBlank())) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "remarks-required",
                    "WARNING validation failures require remarks before Submit.");
        }
        ProcessInstance existing = workflows.findByExerciseId(exerciseId).orElse(null);
        if (existing != null && existing.isAwaitingReview()) {
            return submittedDetails(ownerCcgid, exerciseId);
        }
        if (existing != null && existing.isResubmittable()) {
            return reopenWorkflow(ownerCcgid, exercise, existing, request.remarks(), requestId, now, evaluated, handler);
        }
        if (existing != null) {
            return submittedDetails(ownerCcgid, exerciseId);
        }

        requireDomainHead(exercise);
        validations.deleteByExerciseId(exerciseId);
        validations.flush();
        validations.saveAll(evaluated);
        ProcessInstance workflow = ProcessInstance.start(
                exerciseId, request.remarks(), handler, requestId, now);
        attachScopes(exercise, workflow);
        WorkflowRouter.RoutedStep manager = openManager(workflow, exercise, now);
        workflows.save(workflow);

        exercise.markSubmitted(now);
        stampSubmit(exercise, workflow);
        workflows.save(workflow);
        exerciseRepository.save(exercise);
        mail.notifyApprovalRequested(managerRecipients(exercise, manager), exercise);

        return toDetails(exercise, workflow);
    }

    private SubmittedDetailsView reopenWorkflow(
            String ownerCcgid,
            RstExercise exercise,
            ProcessInstance workflow,
            String remarks,
            UUID requestId,
            Instant now,
            List<ValidationResult> evaluated,
            Handler handler) {
        if (workflow.findActorByRequestId(requestId).isPresent()) {
            return toDetails(exercise, workflow);
        }

        workflow.clearScopes();
        workflows.saveAndFlush(workflow);
        attachScopes(exercise, workflow);

        requireDomainHead(exercise);
        validations.deleteByExerciseId(exercise.getId());
        validations.flush();
        validations.saveAll(evaluated);
        workflow.recordSubmit(handler, remarks, requestId, now);
        WorkflowRouter.RoutedStep manager = openManager(workflow, exercise, now);
        workflows.save(workflow);

        exercise.markSubmitted(now);
        stampSubmit(exercise, workflow);
        workflows.save(workflow);
        exerciseRepository.save(exercise);
        mail.notifyApprovalRequested(managerRecipients(exercise, manager), exercise);
        return toDetails(exercise, workflow);
    }

    private void stampSubmit(RstExercise exercise, ProcessInstance workflow) {
        var event = audits.record(
                AuditObject.exercise(exercise), AuditAction.SUBMIT, "SUPERVISOR", null);
        exercise.setLatestAuditEventId(event.getId());
        for (int i = workflow.getTasks().size() - 1; i >= 0; i--) {
            ProcessTask task = workflow.getTasks().get(i);
            if (task.getNode() != TaskNode.SUBMIT || task.getActors().isEmpty()) {
                continue;
            }
            task.getActors().get(task.getActors().size() - 1).setLatestAuditEventId(event.getId());
            return;
        }
    }

    private WorkflowRouter.RoutedStep managerHop(RstExercise exercise) {
        String supervisorPositionId = exercise.getToolkitSnapshot() == null
                ? null
                : exercise.getToolkitSnapshot().getSupervisorPositionId();
        try {
            return workflowRouter.resolveManager(supervisorPositionId);
        } catch (ApiException ex) {
            return null;
        }
    }

    private WorkflowRouter.RoutedStep openManager(ProcessInstance workflow, RstExercise exercise, Instant now) {
        String supervisorPositionId = exercise.getToolkitSnapshot() == null
                ? null
                : exercise.getToolkitSnapshot().getSupervisorPositionId();
        WorkflowRouter.RoutedStep manager = workflowRouter.resolveManager(supervisorPositionId);
        workflow.openReview(
                TaskNode.SR_MANAGER,
                List.of(new ProcessInstance.Assignee(manager.positionId(), manager.assigneeCcgid())),
                now);
        return manager;
    }

    private List<String> managerRecipients(RstExercise exercise, WorkflowRouter.RoutedStep manager) {
        String center = exercise.getToolkitSnapshot() == null ? null : exercise.getToolkitSnapshot().getCenter();
        List<String> occupants = workforce.boundCcgids(center, manager.positionId());
        if (!occupants.isEmpty()) {
            return occupants;
        }
        if (manager.assigneeCcgid() == null || manager.assigneeCcgid().isBlank()) {
            return List.of();
        }
        return List.of(manager.assigneeCcgid());
    }

    private void attachScopes(RstExercise exercise, ProcessInstance workflow) {
        for (ExerciseSharedKpiLine line : exercise.getSharedKpiLines()) {
            String scopeKey = sha256(
                    line.getCenter() + "|" + line.getSite() + "|" + line.getDomain() + "|"
                            + line.getPl3Code() + "|" + line.getCarrier() + "|"
                            + line.getCustomerCountry());
            workflow.addScope(SubmissionScope.create(
                    scopeKey,
                    "PL3",
                    line.getCenter(),
                    line.getSite(),
                    line.getDomain(),
                    line.getPl1(),
                    line.getPl2(),
                    line.getPl3Code(),
                    line.getPl3Name(),
                    line.getCarrier(),
                    line.getCustomerCountry()));
        }
    }

    /**
     * Returns Submitted Details for the Exercise's submission.
     */
    @Transactional(readOnly = true)
    public SubmittedDetailsView submittedDetails(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        return toSubmittedDetails(exercise, exerciseId);
    }

    /**
     * Returns Submitted Details when the caller may read the Exercise (owner or any
     * user after Submit). Used by Download Summary.
     */
    @Transactional(readOnly = true)
    public SubmittedDetailsView submittedDetailsReadable(String actorCcgid, UUID exerciseId) {
        RstExercise exercise = exercises.requireReadable(actorCcgid, exerciseId);
        return toSubmittedDetails(exercise, exerciseId);
    }

    private SubmittedDetailsView toSubmittedDetails(RstExercise exercise, UUID exerciseId) {
        ProcessInstance workflow = workflows.findByExerciseId(exerciseId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "submission-not-found",
                        "No submission exists for this Exercise."));
        return toDetails(exercise, workflow);
    }

    private List<ValidationResult> evaluateFindings(RstExercise exercise, String actorCcgid) {
        List<ValidationResult> findings = new ArrayList<>();
        findings.add(evaluateDailyVsMonthly(exercise, actorCcgid));
        if (!hasSavedDailyForecast(exercise)) {
            findings.add(ValidationResult.create(
                    exercise.getId(),
                    ValidationRule.DAILY_SIZING_OMITTED,
                    false,
                    ValidationResult.Detail.dailyForecastOmitted(),
                    actorCcgid,
                    clock.instant()));
        }
        ValidationResult tmsRatio = evaluateTmsRatio(exercise, actorCcgid);
        if (tmsRatio != null) {
            findings.add(tmsRatio);
        }
        return findings;
    }

    /**
     * Whether the Official scenario has a saved ACCEPTED Daily forecast.
     * Submit warns when this is false. Daily Volume only decides whether the forecast can be calculated.
     */
    private boolean hasSavedDailyForecast(RstExercise exercise) {
        UUID officialId = exercise.getOfficialScenarioId();
        if (officialId == null) {
            return false;
        }
        return forecastRuns
                .findFirstByScenarioIdAndForecastLevelAndStatusOrderByRunNoDesc(
                        officialId, "DAILY", "ACCEPTED")
                .isPresent();
    }

    private ValidationResult evaluateDailyVsMonthly(RstExercise exercise, String actorCcgid) {
        DailyMonthlyVolumeMath.Result volumes = DailyMonthlyVolumeMath.compare(
                monthlyVolumes.findByExerciseIdOrderByMonthAsc(exercise.getId()),
                dailyVolumes.findByExerciseIdOrderByVolumeDateAsc(exercise.getId()));
        return ValidationResult.create(
                exercise.getId(),
                ValidationRule.DAILY_VS_MONTHLY,
                volumes.passed(),
                ValidationResult.Detail.dailyVsMonthly(
                        volumes.reason(),
                        volumes.comparedMonths(),
                        volumes.mismatches().stream()
                                .map(m -> new ValidationResult.MonthMismatch(
                                        m.month(), m.daily(), m.monthly()))
                                .toList()),
                actorCcgid,
                clock.instant());
    }

    private ValidationResult evaluateTmsRatio(RstExercise exercise, String actorCcgid) {
        var baseline = cycleTimeBaselines.findByExerciseIdAndActiveTrue(exercise.getId()).orElse(null);
        if (baseline == null || !"SYSTEM".equals(baseline.getBaselineType()) || !exercise.hasTmsPeriod()) {
            return null;
        }
        TmsRatioMath.Result ratio = tmsRatioCalculator.compute(exercise);
        if (ratio == null) {
            return null;
        }
        return ValidationResult.create(
                exercise.getId(),
                ValidationRule.TMS_RATIO,
                ratio.passed(),
                ValidationResult.Detail.tmsRatio(
                        ratio.reason(),
                        ratio.ratio(),
                        ratio.tmsVolumeSum(),
                        ratio.dailyVolumeSum(),
                        ratio.missingDateCount(),
                        ratio.missingDates(),
                        TmsRatioMath.THRESHOLD,
                        ratio.denominatorSource(),
                        ratio.monthlyMonthCount()),
                actorCcgid,
                clock.instant());
    }

    private void requireDomainHead(RstExercise exercise) {
        if (!domainHeadConfigured(exercise)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "domain-head-not-configured",
                    "Domain Head is not configured for this Toolkit Center and Domain.");
        }
    }

    private boolean domainHeadConfigured(RstExercise exercise) {
        if (exercise.getToolkitSnapshot() == null) {
            return false;
        }
        return workflowRouter.isCdhConfigured(
                exercise.getToolkitSnapshot().getCenter(),
                exercise.getToolkitSnapshot().getDomain());
    }

    private SubmittedDetailsView toDetails(
            RstExercise exercise,
            ProcessInstance workflow) {
        UUID scenarioId = exercise.getOfficialScenarioId();
        String scenarioName = scenarioId == null
                ? null
                : scenarios.findById(scenarioId).map(s -> s.getName()).orElse(null);
        Map<String, String> displayNames = displayNames(workflow);
        List<ScopeView> scopes = workflow.getScopes().stream()
                .map(s -> new ScopeView(
                        s.getScopeLevel(), s.getCenter(), s.getSite(), s.getDomain(),
                        s.getPl3Code(), s.getCarrier(), s.getCustomerCountry()))
                .toList();
        List<StepView> steps = workflowViews.steps(workflow, displayNames);
        List<ActionView> actions = workflowViews.actions(workflow, displayNames);
        String requiredRole = workflow.findCurrentPendingTask()
                .map(task -> task.getNode().roleCode())
                .orElseGet(() -> {
                    TaskNode node = TaskNode.reviewOf(workflow.getCurrentStep());
                    return node == null ? null : node.roleCode();
                });
        ApprovalWorkspaceView workspace = workspaceAssembler.completed(
                workflow, exercise, null, displayNames);
        return new SubmittedDetailsView(
                exercise.getId(),
                exercise.getExerciseCode(),
                ExerciseLifecycle.workflowStatus(workflow),
                exercise.getSubmittedAt(),
                scenarioId,
                scenarioName,
                workflow.getId(),
                workflow.submissionStatus(),
                workflow.getCurrentStep(),
                requiredRole,
                workflow.getRemarks(),
                scopes,
                steps,
                actions,
                workspace,
                latestFindings(exercise.getId()));
    }

    private Map<String, String> displayNames(ProcessInstance workflow) {
        Set<String> ids = new HashSet<>();
        workflow.getTasks().forEach(task -> task.getActors().forEach(actor -> {
            if (actor.getCcgid() != null) {
                ids.add(actor.getCcgid());
            }
        }));
        Map<String, String> names = new HashMap<>();
        for (String ccgid : ids) {
            names.put(ccgid, workforce.displayNameByCcgid(ccgid));
        }
        return names;
    }

    private UUID requireOfficialPackage(RstExercise exercise) {
        UUID scenarioId = scenarioService.requireOfficialScenarioId(exercise);
        Scenario scenario = scenarios.findByIdAndExerciseIdAndDeletedFalse(scenarioId, exercise.getId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "official-scenario-required",
                        "Set a scenario as Official before Submit."));
        officialReadiness.requireReady(scenario, "Submit");
        return scenarioId;
    }

    private ProcessInstance processOf(UUID exerciseId) {
        return workflows.findByExerciseId(exerciseId).orElse(null);
    }

    private TimesheetAlignmentView align(RstExercise exercise) {
        ExerciseToolkitSnapshot snapshot = exercise.getToolkitSnapshot();
        List<TimesheetAlignment.Key> keys = exercise.getSharedKpiLines().stream()
                .map(item -> new TimesheetAlignment.Key(
                        item.getCarrier(), item.getSite(), item.getCustomerCountry()))
                .toList();
        if (snapshot == null) {
            return TimesheetAlignmentView.from(
                    TimesheetAlignment.evaluate(false, null, keys, Map.of()));
        }
        return TimesheetAlignmentView.from(
                workforce.align(
                        snapshot.getCenter(), snapshot.getSupervisorPositionId(), snapshot.getPl3Code(), keys),
                workforce.sourceMode(snapshot.getCenter()));
    }

    private static boolean remarksRequired(List<ValidationFinding> findings) {
        return findings.stream().anyMatch(f -> f.severity().requiresRemarksWhenFailed());
    }

    private static boolean submitBlocked(List<ValidationFinding> findings) {
        return findings.stream().anyMatch(f -> f.severity().blocksSubmitWhenFailed());
    }

    private List<ValidationFinding> latestFindings(UUID exerciseId) {
        LinkedHashMap<ValidationRule, ValidationResult> latest = new LinkedHashMap<>();
        for (ValidationResult row : validations.findByExerciseIdOrderByEvaluatedAtAscRuleCodeAsc(exerciseId)) {
            latest.put(row.getRuleCode(), row);
        }
        return latest.values().stream().map(ValidationFinding::from).toList();
    }

    private static ValidationFinding toFinding(ValidationResult result) {
        return ValidationFinding.from(result);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
