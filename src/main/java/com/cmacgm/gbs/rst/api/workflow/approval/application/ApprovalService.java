package com.cmacgm.gbs.rst.api.workflow.approval.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditActorView;
import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.ExerciseVolumeTrainingService;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitAssociatedDataService;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseTeamSetup;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.SupportWorkloadMath;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseProductionSupportItemRepository;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseTeamSetupRepository;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.time.CenterDates;
import com.cmacgm.gbs.rst.api.common.time.MonthKeys;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.governance.application.CommaTokens;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseSharedKpiLine;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseToolkitSnapshot;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.WorkingDaysService;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.sizing.SizingMath;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.Scenario;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ScenarioRepository;
import com.cmacgm.gbs.rst.api.exercise.submission.api.dto.ValidationFinding;
import com.cmacgm.gbs.rst.api.exercise.submission.domain.ValidationResult;
import com.cmacgm.gbs.rst.api.exercise.submission.domain.ValidationRule;
import com.cmacgm.gbs.rst.api.exercise.submission.persistence.ValidationResultRepository;
import com.cmacgm.gbs.rst.api.mail.application.MailNotificationService;
import com.cmacgm.gbs.rst.api.mail.application.MailNotificationService.OwnerOutcome;
import com.cmacgm.gbs.rst.api.security.Handler;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetAlignment;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.workflow.api.dto.ActionView;
import com.cmacgm.gbs.rst.api.workflow.api.dto.ScopeView;
import com.cmacgm.gbs.rst.api.workflow.api.dto.StepView;
import com.cmacgm.gbs.rst.api.workflow.application.WorkflowRouter;
import com.cmacgm.gbs.rst.api.workflow.application.WorkflowViews;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ApprovalDetailView;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ApprovalQueueItem;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ApprovalQueueView;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ApprovalWorkspaceView;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ApproveRequest;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.QueueMetrics;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.QueueQuery;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ReturnRequest;
import com.cmacgm.gbs.rst.api.workflow.domain.ActorStatus;
import com.cmacgm.gbs.rst.api.workflow.domain.ExerciseLifecycle;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessInstance;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessStatus;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessTask;
import com.cmacgm.gbs.rst.api.workflow.domain.TaskActor;
import com.cmacgm.gbs.rst.api.workflow.domain.TaskNode;
import com.cmacgm.gbs.rst.api.workflow.domain.TaskStatus;
import com.cmacgm.gbs.rst.api.workflow.domain.WorkflowAging;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approver queue, review detail, Approve, and Return.
 */
@Service
public class ApprovalService {

    private static final Set<ProcessStatus> OPEN_STATUSES = Set.of(ProcessStatus.OPEN);
    private static final Set<ProcessStatus> QUEUE_STATUSES = Set.of(
            ProcessStatus.OPEN, ProcessStatus.FINISHED);

    private final ProcessInstanceRepository workflows;
    private final RstExerciseRepository exercises;
    private final ScenarioRepository scenarios;
    private final ExerciseTeamSetupRepository teamSetups;
    private final ExerciseProductionSupportItemRepository supportItems;
    private final WorkingDaysService workingDaysService;
    private final WorkforceRead workforce;
    private final WorkflowRouter workflowRouter;
    private final WorkflowViews workflowViews;
    private final ApprovalWorkspaceAssembler workspaceAssembler;
    private final ExerciseVolumeTrainingService volumeTraining;
    private final ToolkitAssociatedDataService toolkitAssociatedData;
    private final MailNotificationService mail;
    private final ValidationResultRepository validations;
    private final AuditRecorder audits;
    private final ApprovalActorResolver actors;
    private final Clock clock;

    /**
     * Creates the Approval service.
     */
    public ApprovalService(
            ProcessInstanceRepository workflows,
            RstExerciseRepository exercises,
            ScenarioRepository scenarios,
            ExerciseTeamSetupRepository teamSetups,
            ExerciseProductionSupportItemRepository supportItems,
            WorkingDaysService workingDaysService,
            WorkforceRead workforce,
            WorkflowRouter workflowRouter,
            WorkflowViews workflowViews,
            ApprovalWorkspaceAssembler workspaceAssembler,
            ExerciseVolumeTrainingService volumeTraining,
            ToolkitAssociatedDataService toolkitAssociatedData,
            MailNotificationService mail,
            ValidationResultRepository validations,
            AuditRecorder audits,
            ApprovalActorResolver actors,
            Clock clock) {
        this.workflows = workflows;
        this.exercises = exercises;
        this.scenarios = scenarios;
        this.teamSetups = teamSetups;
        this.supportItems = supportItems;
        this.workingDaysService = workingDaysService;
        this.workforce = workforce;
        this.workflowRouter = workflowRouter;
        this.workflowViews = workflowViews;
        this.workspaceAssembler = workspaceAssembler;
        this.volumeTraining = volumeTraining;
        this.toolkitAssociatedData = toolkitAssociatedData;
        this.mail = mail;
        this.validations = validations;
        this.audits = audits;
        this.actors = actors;
        this.clock = clock;
    }

    /**
     * Lists submissions for the Approver queue, applying the given filters on the server.
     *
     * <p>Awaiting Review only includes submissions whose current pending actor is assigned
     * to a Timesheet position the caller occupies. Completed Task is one row per finished
     * review visit (Approve / Return) for that position, including earlier cycles after a
     * resubmit.
     *
     * @param principal current approver
     * @param query tab, status, and field filters
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of filtered rows, filter options, and awaiting-me metrics
     */
    @Transactional(readOnly = true)
    public ApprovalQueueView queue(
            RstPrincipal principal, QueueQuery query, int page, int pageSize, String sort, String direction) {
        if (principal == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED, "unauthenticated", "Authentication is required.");
        }
        Set<String> myPositions = workflowRouter.positionsFor(principal);
        List<ApprovalQueueItem> awaiting = listItems(
                resolveOpenFilter(query.status()), myPositions, true, true);
        List<ApprovalQueueItem> source;
        if (query.completed()) {
            source = listItems(QUEUE_STATUSES, myPositions, false, false).stream()
                    .sorted(Comparator.comparing(
                            ApprovalQueueItem::myCompletedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
        } else {
            source = awaiting;
        }
        List<ApprovalQueueItem> items = source.stream()
                .filter(item -> matches(item, query))
                .toList();
        PageResponse<ApprovalQueueItem> paged = PageResponse.ofList(
                ApprovalQueueSort.order(items, sort, direction), page, pageSize);
        return new ApprovalQueueView(
                paged.items(),
                paged.page(),
                paged.pageSize(),
                paged.total(),
                paged.totalPages(),
                toMetrics(awaiting),
                distinctNames(source, ApprovalQueueItem::toolkitName),
                distinctNames(source, ApprovalQueueItem::pl3Name),
                distinctNames(source, ApprovalQueueItem::center),
                distinctNames(source, ApprovalQueueItem::domain),
                distinctValues(source, ApprovalQueueItem::carriers),
                distinctValues(source, ApprovalQueueItem::sites),
                distinctValues(source, ApprovalQueueItem::customerCountries));
    }

    private List<ApprovalQueueItem> listItems(
            Set<ProcessStatus> statuses, Set<String> myPositions, boolean awaitingOnly, boolean byAging) {
        Map<String, String> names = new HashMap<>();
        List<ApprovalQueueItem> items = new ArrayList<>();
        for (ProcessInstance workflow : workflows.findByStatusInOrderBySubmittedAtDesc(statuses)) {
            RstExercise exercise = exercises.findById(workflow.getExerciseId()).orElse(null);
            if (exercise == null || exercise.isDeleted()) {
                continue;
            }
            if (awaitingOnly) {
                if (!isAwaitingMyPosition(workflow, myPositions)) {
                    continue;
                }
                items.add(toQueueItem(workflow, exercise, names, positionDecision(workflow, myPositions)));
                continue;
            }
            for (TaskActor mine : workflow.completedReviewActorsForPositions(myPositions)) {
                items.add(toQueueItem(
                        workflow,
                        exercise,
                        names,
                        mine,
                        workflow.submittedAtFor(mine.getTask())));
            }
        }
        if (byAging) {
            items.sort(Comparator.comparing(
                    ApprovalQueueItem::agingDays, Comparator.nullsLast(Comparator.reverseOrder())));
        }
        return items;
    }

    private static QueueMetrics toMetrics(List<ApprovalQueueItem> awaiting) {
        int overdue = 0;
        int dueSoon = 0;
        int highRisk = 0;
        for (ApprovalQueueItem item : awaiting) {
            int days = item.agingDays() == null ? 0 : item.agingDays();
            if (days >= 5) {
                dueSoon++;
                highRisk++;
            } else if (days >= 2) {
                overdue++;
            }
        }
        return new QueueMetrics(awaiting.size(), overdue, dueSoon, highRisk);
    }

    private static List<String> distinctNames(
            List<ApprovalQueueItem> items, Function<ApprovalQueueItem, String> getter) {
        return items.stream()
                .map(getter)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .sorted()
                .toList();
    }

    private static List<String> distinctValues(
            List<ApprovalQueueItem> items, Function<ApprovalQueueItem, List<String>> getter) {
        return items.stream()
                .map(getter)
                .filter(values -> values != null && !values.isEmpty())
                .flatMap(List::stream)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .sorted()
                .toList();
    }

    private static boolean containsValue(List<String> values, String selected) {
        return values != null && values.contains(selected);
    }

    private static boolean matches(ApprovalQueueItem item, QueueQuery query) {
        if (hasText(query.exerciseCode())) {
            String code = item.exerciseCode() == null ? "" : item.exerciseCode();
            if (!code.toLowerCase(Locale.ROOT)
                    .contains(query.exerciseCode().trim().toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        if (hasText(query.toolkitName()) && !query.toolkitName().equals(item.toolkitName())) {
            return false;
        }
        if (hasText(query.center()) && !query.center().equals(item.center())) {
            return false;
        }
        if (hasText(query.domain()) && !query.domain().equals(item.domain())) {
            return false;
        }
        if (hasText(query.pl3Name()) && !query.pl3Name().equals(item.pl3Name())) {
            return false;
        }
        if (hasText(query.carrier()) && !containsValue(item.carriers(), query.carrier())) {
            return false;
        }
        if (hasText(query.site()) && !containsValue(item.sites(), query.site())) {
            return false;
        }
        if (hasText(query.customerCountry())
                && !containsValue(item.customerCountries(), query.customerCountry())) {
            return false;
        }
        if (hasText(query.sizingMonth()) && !query.sizingMonth().trim().equals(item.sizingMonth())) {
            return false;
        }
        LocalDate submitted = CenterDates.dateOf(item.submittedAt(), item.center());
        if (query.submittedFrom() != null
                && (submitted == null || submitted.isBefore(query.submittedFrom()))) {
            return false;
        }
        if (query.submittedTo() != null
                && (submitted == null || submitted.isAfter(query.submittedTo()))) {
            return false;
        }
        LocalDate completedAt = CenterDates.dateOf(item.myCompletedAt(), item.center());
        if (query.completedFrom() != null
                && (completedAt == null || completedAt.isBefore(query.completedFrom()))) {
            return false;
        }
        if (query.completedTo() != null
                && (completedAt == null || completedAt.isAfter(query.completedTo()))) {
            return false;
        }
        if (hasText(query.decision()) && !query.decision().equals(item.myDecision())) {
            return false;
        }
        return true;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Returns Approver review detail for a submission (Submitted Details fields).
     *
     * @param principal current approver (used to set {@code canDecide} from position ownership)
     * @param submissionId submission id
     * @return review detail
     */
    @Transactional(readOnly = true)
    public ApprovalDetailView detail(RstPrincipal principal, UUID submissionId) {
        Loaded loaded = load(submissionId);
        return toDetail(loaded, principal);
    }

    /**
     * Approves the current READY workflow step.
     *
     * <p>Steps 1–2 advance the READY hop; status stays OPEN. Step 3 marks
     * the workflow and Exercise APPROVED.
     *
     * @param principal acting approver
     * @param submissionId submission id
     * @param request approve payload
     * @return updated review detail
     */
    @Transactional
    public ApprovalDetailView approve(RstPrincipal principal, UUID submissionId, ApproveRequest request) {
        Loaded loaded = load(submissionId);
        if (!loaded.workflow().isAwaitingReview()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "submission-not-awaiting",
                    "Submission is not awaiting approval.");
        }
        UUID requestId = request.requestId() == null ? UUID.randomUUID() : request.requestId();
        if (loaded.workflow().findActorByRequestId(requestId).isPresent()) {
            return toDetail(loaded, principal);
        }

        ProcessTask current = loaded.workflow().findCurrentPendingTask()
                .orElseThrow(() -> new ApiException(
                        HttpStatus.CONFLICT,
                        "workflow-step-not-ready",
                        "Current workflow step is not READY."));
        TaskActor actor = requirePendingActor(principal, current);
        Handler handler = actors.handlerFor(principal);
        Instant now = clock.instant();
        loaded.workflow().approve(actor, request.comments(), requestId, now);
        stampDecision(loaded, actor, AuditAction.APPROVE, handler, null);

        List<String> nextApprovers = List.of();
        boolean notifyLth = false;
        boolean notifyOwnerApproved = false;
        if (current.getStatus() == TaskStatus.APPROVED) {
            TaskNode next = current.getNode().nextReview();
            if (next == TaskNode.DOMAIN_HEAD) {
                String center = toolkitCenter(loaded.exercise());
                WorkflowRouter.RoutedStep cdh = workflowRouter.resolveCdh(
                        center,
                        toolkitDomain(loaded.exercise()),
                        request.nextPositionId());
                loaded.workflow().openReview(
                        next,
                        List.of(new ProcessInstance.Assignee(cdh.positionId(), cdh.assigneeCcgid())),
                        now);
                nextApprovers = positionRecipients(center, cdh.positionId(), cdh.assigneeCcgid());
            } else if (next == TaskNode.LOCAL_TRANSFORMATION_HEAD) {
                String center = toolkitCenter(loaded.exercise());
                WorkflowRouter.RoutedStep lth = workflowRouter.resolveLth(center);
                loaded.workflow().openReview(
                        next,
                        List.of(new ProcessInstance.Assignee(lth.positionId(), lth.assigneeCcgid())),
                        now);
                nextApprovers = workflowRouter.liveLthCcgids(center);
                notifyLth = nextApprovers.isEmpty();
            } else if (current.getNode() == TaskNode.LOCAL_TRANSFORMATION_HEAD) {
                volumeTraining.freezeOfficialTrainingAndUpsert(
                        loaded.exercise(), principal.ccgid(), now);
                toolkitAssociatedData.replaceSnapshots(
                        loaded.exercise(), principal.ccgid(), now);
                RstExercise exercise = loaded.exercise();
                exercise.markApproved(now);
                audits.recordHandler(
                        AuditObject.toolkit(
                                exercise.getToolkitId(), exercise.getToolkitSnapshot().getToolkitName()),
                        AuditAction.UPDATE,
                        handler,
                        actor.getPositionId(),
                        AuditDetail.ofNote("Volume and Associated Data were updated from approved Exercise "
                                + exercise.getExerciseCode() + "."));
                notifyOwnerApproved = true;
            }
        }

        persist(loaded);
        if (!nextApprovers.isEmpty()) {
            mail.notifyApprovalRequested(nextApprovers, loaded.exercise());
        } else if (notifyLth) {
            mail.notifyLthApprovalRequested(toolkitCenter(loaded.exercise()), loaded.exercise());
        } else if (notifyOwnerApproved) {
            mail.notifyOwner(
                    OwnerOutcome.APPROVED,
                    loaded.exercise().getOwnerCcgid(),
                    loaded.exercise(),
                    request.comments());
        }
        return toDetail(loaded, principal);
    }

    /**
     * Returns the submission to the Supervisor with required comments.
     *
     * @param principal acting approver
     * @param submissionId submission id
     * @param request return payload (comments required)
     * @return updated review detail
     */
    @Transactional
    public ApprovalDetailView returnToSupervisor(
            RstPrincipal principal, UUID submissionId, ReturnRequest request) {
        if (request.comments() == null || request.comments().isBlank()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "comments-required",
                    "Return comments are required.");
        }
        Loaded loaded = load(submissionId);
        if (!loaded.workflow().isAwaitingReview()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "submission-not-awaiting",
                    "Submission is not awaiting approval.");
        }
        UUID requestId = request.requestId() == null ? UUID.randomUUID() : request.requestId();
        if (loaded.workflow().findActorByRequestId(requestId).isPresent()) {
            return toDetail(loaded, principal);
        }

        ProcessTask current = loaded.workflow().findCurrentPendingTask()
                .orElseThrow(() -> new ApiException(
                        HttpStatus.CONFLICT,
                        "workflow-step-not-ready",
                        "Current workflow step is not READY."));
        TaskActor actor = requirePendingActor(principal, current);
        Handler handler = actors.handlerFor(principal);
        Instant now = clock.instant();
        loaded.workflow().returnToSupervisor(actor, request.comments(), requestId, now);
        stampDecision(loaded, actor, AuditAction.RETURN, handler, request.comments());
        reopenExercise(loaded, principal.ccgid(), now);
        persist(loaded);
        mail.notifyOwner(
                OwnerOutcome.RETURNED,
                loaded.exercise().getOwnerCcgid(),
                loaded.exercise(),
                request.comments());
        Set<String> exclude = new HashSet<>();
        exclude.add(loaded.exercise().getOwnerCcgid());
        if (handler.subjectCcgid() != null) {
            exclude.add(handler.subjectCcgid());
        }
        if (handler.hasActor()) {
            exclude.add(handler.actorCcgid());
        }
        mail.notifyPriorApproversReturned(
                loaded.workflow().priorApproverCcgids(exclude, actorCcgids(loaded.workflow())),
                loaded.exercise(),
                request.comments());
        return toDetail(loaded, principal);
    }

    private void stampDecision(
            Loaded loaded, TaskActor actor, AuditAction action, Handler handler, String comments) {
        var event = audits.recordHandler(
                AuditObject.exercise(loaded.exercise()),
                action,
                handler,
                actor.getPositionId(),
                AuditDetail.ofNote(comments));
        actor.setLatestAuditEventId(event.getId());
        loaded.exercise().setLatestAuditEventId(event.getId());
    }

    private Map<UUID, String> actorCcgids(ProcessInstance workflow) {
        Map<UUID, String> ccgids = new HashMap<>();
        audits.actors(workflow.getTasks().stream()
                        .flatMap(task -> task.getActors().stream())
                        .map(TaskActor::getLatestAuditEventId)
                        .toList())
                .forEach((id, view) -> {
                    if (view.actorCcgid() != null && !view.actorCcgid().isBlank()) {
                        ccgids.put(id, view.actorCcgid());
                    }
                });
        return ccgids;
    }

    /**
     * Reopens the Exercise after Return.
     * Keeps the Official Scenario pointer and status; Official is only a flag.
     * Associated Data and scenario content are not rewritten.
     */
    private void reopenExercise(Loaded loaded, String actorCcgid, Instant now) {
        RstExercise exercise = loaded.exercise();
        exercise.markReturned();
    }

    private Loaded load(UUID submissionId) {
        ProcessInstance workflow = workflows.findById(submissionId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "submission-not-found", "The Submission was not found."));
        RstExercise exercise = exercises.findById(workflow.getExerciseId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "exercise-not-found", "The Exercise was not found."));
        return new Loaded(workflow, exercise);
    }

    private void persist(Loaded loaded) {
        workflows.save(loaded.workflow());
        exercises.save(loaded.exercise());
    }

    private ApprovalDetailView toDetail(Loaded loaded, RstPrincipal principal) {
        UUID scenarioId = loaded.exercise().getOfficialScenarioId();
        String scenarioName = scenarioId == null
                ? null
                : scenarios.findById(scenarioId).map(Scenario::getName).orElse(null);
        Map<String, String> displayNames = displayNames(loaded.workflow());
        List<ScopeView> scopes = loaded.workflow().getScopes().stream()
                .map(s -> new ScopeView(
                        s.getScopeLevel(), s.getCenter(), s.getSite(), s.getDomain(),
                        s.getPl3Code(), s.getCarrier(), s.getCustomerCountry()))
                .toList();
        List<StepView> steps = workflowViews.steps(loaded.workflow(), displayNames);
        List<ActionView> actions = workflowViews.actions(loaded.workflow(), displayNames);
        String requiredRole = loaded.workflow().findCurrentPendingTask()
                .map(task -> task.getNode().roleCode())
                .orElseGet(() -> roleForStep(loaded.workflow().getCurrentStep()));
        boolean canDecide = loaded.workflow().isAwaitingReview()
                && loaded.workflow().findCurrentPendingTask()
                        .flatMap(task -> task.findPendingActor(workflowRouter.positionsFor(principal)))
                        .isPresent();
        ApprovalWorkspaceView workspace = canDecide
                ? workspaceAssembler.inProgress(
                        loaded.workflow(),
                        loaded.exercise(),
                        displayNames)
                : workspaceAssembler.completed(
                        loaded.workflow(),
                        loaded.exercise(),
                        principal,
                        displayNames);
        return new ApprovalDetailView(
                loaded.exercise().getId(),
                loaded.exercise().getExerciseCode(),
                ExerciseLifecycle.workflowStatus(loaded.workflow()),
                loaded.exercise().getSubmittedAt(),
                scenarioId,
                scenarioName,
                loaded.workflow().getId(),
                loaded.workflow().submissionStatus(),
                loaded.workflow().getCurrentStep(),
                requiredRole,
                loaded.workflow().getRemarks(),
                scopes,
                steps,
                actions,
                canDecide,
                workspace,
                latestFindings(loaded.exercise().getId()));
    }

    private List<ValidationFinding> latestFindings(UUID exerciseId) {
        LinkedHashMap<ValidationRule, ValidationResult> latest = new LinkedHashMap<>();
        for (ValidationResult row : validations.findByExerciseIdOrderByEvaluatedAtAscRuleCodeAsc(exerciseId)) {
            latest.put(row.getRuleCode(), row);
        }
        return latest.values().stream().map(ValidationFinding::from).toList();
    }

    private ApprovalQueueItem toQueueItem(
            ProcessInstance workflow,
            RstExercise exercise,
            Map<String, String> names,
            TaskActor mine) {
        return toQueueItem(workflow, exercise, names, mine, workflow.getSubmittedAt());
    }

    private ApprovalQueueItem toQueueItem(
            ProcessInstance workflow,
            RstExercise exercise,
            Map<String, String> names,
            TaskActor mine,
            Instant submittedAt) {
        var snapshot = exercise.getToolkitSnapshot();
        String toolkitName = snapshot != null ? snapshot.getToolkitName() : "";
        String pl1 = snapshot != null ? snapshot.getPl1() : "";
        String pl2 = snapshot != null ? snapshot.getPl2() : "";
        String pl3Name = snapshot != null ? snapshot.getPl3Name() : "";
        String center = snapshot != null ? snapshot.getCenter() : "";
        String domain = snapshot != null ? snapshot.getDomain() : "";
        String sizingMonth = MonthKeys.formatYearMonth(exercise.getSizingMonth());
        List<String> carriers = distinctKpi(exercise, ExerciseSharedKpiLine::getCarrier);
        List<String> sites = distinctKpi(exercise, ExerciseSharedKpiLine::getSite);
        List<String> customerCountries = CommaTokens.distinct(
                exercise.getSharedKpiLines().stream()
                        .map(ExerciseSharedKpiLine::getCustomerCountry)
                        .toList());
        String supervisor = displayName(exercise.getOwnerCcgid(), names);

        BigDecimal deliveryHc = deliveryHc(exercise);
        UUID scenarioId = exercise.getOfficialScenarioId();
        BigDecimal rightSizingHc = rightSizingHc(scenarioId);
        ExerciseTeamSetup setup = teamSetups.findById(exercise.getId()).orElse(null);
        BigDecimal productionSupport = productionSupport(exercise.getId(), setup);
        BigDecimal capacityCreation = rightSizingHc == null
                ? null
                : SizingMath.capacityCreation(
                        SizingMath.actualHeadcount(setup == null ? null : setup.totalAgents()),
                        rightSizingHc,
                        productionSupport);

        TaskActor previous = WorkflowAging.lastApprove(workflow);
        TaskActor last = lastCompletedActor(workflow);
        String previousStep = previous == null || previous.getTask() == null
                ? null
                : reviewStageLabel(previous.getTask().getNode().roleCode());
        AuditActorView previousActorBy = last != null
                ? actors.fromActor(last, names)
                : null;
        String previousActor = previousActorBy != null
                ? previousActorBy.displayName()
                : supervisor;
        Instant previousStepAt = last != null ? last.getActedAt() : workflow.getSubmittedAt();
        Instant agingFrom = WorkflowAging.currentStepStartedAt(workflow, workflow.getSubmittedAt());
        int agingDays = CenterDates.daysBetween(agingFrom, clock.instant(), center);

        Instant archivedAt = archivedAt(exercise, workflow);
        Integer reviewDurationDays = workflow.isAwaitingReview()
                ? null
                : CenterDates.daysBetween(workflow.getSubmittedAt(), archivedAt, center);
        String myDecision = mine == null
                ? null
                : decisionLabel(mine.getStatus());
        Instant myCompletedAt = mine == null ? null : mine.getActedAt();
        String completedStep = mine == null || mine.getTask() == null
                ? null
                : reviewStageLabel(mine.getTask().getNode().roleCode());
        AuditActorView actedBy = mine == null || mine.getActedAt() == null
                ? null
                : actors.fromActor(mine, names);

        return new ApprovalQueueItem(
                workflow.getId(),
                mine == null ? null : mine.getId(),
                exercise.getId(),
                exercise.getExerciseCode(),
                center,
                domain,
                pl1,
                pl2,
                pl3Name,
                toolkitName,
                sizingMonth,
                carriers,
                sites,
                customerCountries,
                supervisor,
                deliveryHc,
                rightSizingHc,
                productionSupport,
                capacityCreation,
                previousStep,
                previousActor,
                previousStepAt,
                agingDays,
                exercise.getCreatedAt(),
                submittedAt,
                archivedAt,
                finalStatus(workflow.submissionStatus()),
                reviewDurationDays,
                workflow.submissionStatus(),
                myDecision,
                myCompletedAt,
                completedStep,
                workflow.isAwaitingReview() && structuralDrift(exercise, snapshot),
                previousActorBy,
                actedBy);
    }

    private boolean structuralDrift(RstExercise exercise, ExerciseToolkitSnapshot snapshot) {
        if (snapshot == null) {
            return false;
        }
        List<TimesheetAlignment.Key> keys = exercise.getSharedKpiLines().stream()
                .map(item -> new TimesheetAlignment.Key(
                        item.getCarrier(), item.getSite(), item.getCustomerCountry()))
                .toList();
        return workforce.align(snapshot.getCenter(), snapshot.getSupervisorPositionId(), snapshot.getPl3Code(), keys)
                .structuralDrift();
    }

    private static List<String> distinctKpi(
            RstExercise exercise, Function<ExerciseSharedKpiLine, String> getter) {
        return exercise.getSharedKpiLines().stream()
                .map(getter)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .toList();
    }

    private BigDecimal deliveryHc(RstExercise exercise) {
        BigDecimal sum = BigDecimal.ZERO;
        for (ExerciseSharedKpiLine line : exercise.getSharedKpiLines()) {
            if (line.getDeliveryHc() != null) {
                sum = sum.add(line.getDeliveryHc());
            }
        }
        return sum;
    }

    private BigDecimal rightSizingHc(UUID scenarioId) {
        if (scenarioId == null) {
            return null;
        }
        Scenario scenario = scenarios.findById(scenarioId).orElse(null);
        if (scenario == null) {
            return null;
        }
        return scenario.getRightSizingHc();
    }

    private BigDecimal productionSupport(UUID exerciseId, ExerciseTeamSetup setup) {
        return SupportWorkloadMath.totalSupportFte(
                supportItems.findByExerciseIdAndDeletedFalseOrderByCategoryAscActivityAsc(exerciseId),
                setup,
                workingDaysService.workingDaysPerYear(exerciseId));
    }

    private static TaskActor lastCompletedActor(ProcessInstance workflow) {
        if (workflow == null) {
            return null;
        }
        return workflow.getTasks().stream()
                .flatMap(task -> task.getActors().stream())
                .filter(actor -> actor.getStatus() == ActorStatus.APPROVED)
                .max(Comparator.comparing(TaskActor::getActedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .orElse(null);
    }

    private Instant archivedAt(RstExercise exercise, ProcessInstance workflow) {
        if (exercise.getValidatedAt() != null) {
            return exercise.getValidatedAt();
        }
        if (workflow != null) {
            Instant fromAction = workflow.getTasks().stream()
                    .flatMap(task -> task.getActors().stream())
                    .filter(actor -> actor.getStatus() == ActorStatus.RETURNED)
                    .map(TaskActor::getActedAt)
                    .max(Instant::compareTo)
                    .orElse(lastTouched(exercise));
            return fromAction != null ? fromAction : workflow.getSubmittedAt();
        }
        return lastTouched(exercise);
    }

    private Instant lastTouched(RstExercise exercise) {
        Instant audited = audits.occurredAt(exercise.getLatestAuditEventId());
        return audited != null ? audited : exercise.getCreatedAt();
    }

    private static String finalStatus(String submissionStatus) {
        if ("APPROVED".equals(submissionStatus)) {
            return "Approved";
        }
        if ("RETURNED".equals(submissionStatus)) {
            return "Returned";
        }
        return null;
    }

    private String displayName(String ccgid, Map<String, String> names) {
        if (ccgid == null) {
            return null;
        }
        return names.computeIfAbsent(ccgid, workforce::displayNameByCcgid);
    }

    private Map<String, String> displayNames(ProcessInstance workflow) {
        Set<String> ids = new HashSet<>();
        workflow.getTasks().forEach(task -> task.getActors().forEach(actor -> {
            if (actor.getCcgid() != null) {
                ids.add(actor.getCcgid());
            }
        }));
        audits.actors(workflow.getTasks().stream()
                        .flatMap(task -> task.getActors().stream())
                        .map(TaskActor::getLatestAuditEventId)
                        .toList())
                .values()
                .forEach(view -> {
                    if (view.actorCcgid() != null) {
                        ids.add(view.actorCcgid());
                    }
                    if (view.subjectCcgid() != null) {
                        ids.add(view.subjectCcgid());
                    }
                });
        Map<String, String> names = new HashMap<>();
        for (String ccgid : ids) {
            names.put(ccgid, workforce.displayNameByCcgid(ccgid));
        }
        return names;
    }

    private static Set<ProcessStatus> resolveOpenFilter(String status) {
        if (status == null || status.isBlank() || "AWAITING".equalsIgnoreCase(status)
                || "OPEN".equalsIgnoreCase(status)) {
            return OPEN_STATUSES;
        }
        String normalized = status.trim().toUpperCase();
        if ("OPEN".equals(normalized)) {
            return OPEN_STATUSES;
        }
        if (normalized.startsWith("AWAITING")) {
            return OPEN_STATUSES;
        }
        throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "invalid-status-filter",
                "status must be AWAITING, OPEN, or omitted.");
    }

    private TaskActor requirePendingActor(RstPrincipal principal, ProcessTask current) {
        Set<String> myPositions = workflowRouter.positionsFor(principal);
        return current.findPendingActor(myPositions)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN,
                        "not-current-reviewer",
                        "This submission is awaiting " + current.getNode().roleCode() + " review."));
    }

    private boolean isAwaitingMyPosition(ProcessInstance workflow, Set<String> myPositions) {
        if (workflow == null || !workflow.isAwaitingReview()) {
            return false;
        }
        return workflow.findCurrentPendingTask()
                .flatMap(task -> task.findPendingActor(myPositions))
                .isPresent();
    }

    private TaskActor positionDecision(ProcessInstance workflow, Set<String> myPositions) {
        if (workflow == null) {
            return null;
        }
        List<TaskActor> actors = workflow.completedReviewActorsForPositions(myPositions);
        return actors.isEmpty() ? null : actors.get(actors.size() - 1);
    }

    private List<String> positionRecipients(String center, String positionId, String fallbackCcgid) {
        List<String> occupants = workforce.boundCcgids(center, positionId);
        if (!occupants.isEmpty()) {
            return occupants;
        }
        if (fallbackCcgid == null || fallbackCcgid.isBlank()) {
            return List.of();
        }
        return List.of(fallbackCcgid);
    }

    private static String toolkitCenter(RstExercise exercise) {
        if (exercise == null || exercise.getToolkitSnapshot() == null) {
            return null;
        }
        return exercise.getToolkitSnapshot().getCenter();
    }

    private static String toolkitDomain(RstExercise exercise) {
        if (exercise == null || exercise.getToolkitSnapshot() == null) {
            return null;
        }
        return exercise.getToolkitSnapshot().getDomain();
    }

    private static String decisionLabel(ActorStatus status) {
        return switch (status) {
            case APPROVED -> "Approved";
            case RETURNED -> "Returned";
            default -> null;
        };
    }

    private static String reviewStageLabel(String role) {
        if (role == null) {
            return null;
        }
        return switch (role) {
            case "SR_MANAGER" -> "Manager Review";
            case "DOMAIN_HEAD" -> "Center Delivery Head Review";
            case "LOCAL_TRANSFORMATION_HEAD" -> "Local Transformation Head Review";
            default -> role;
        };
    }

    private static String roleForStep(Short step) {
        if (step == null) {
            return null;
        }
        return switch (step) {
            case 1 -> "SR_MANAGER";
            case 2 -> "DOMAIN_HEAD";
            case 3 -> "LOCAL_TRANSFORMATION_HEAD";
            default -> null;
        };
    }

    private record Loaded(ProcessInstance workflow, RstExercise exercise) {
    }
}
