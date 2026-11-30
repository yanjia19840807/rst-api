package com.cmacgm.gbs.rst.api.governance.application;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.time.CenterDates;
import com.cmacgm.gbs.rst.api.common.time.MonthKeys;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseProductionSupportItem;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseTeamSetup;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.SupportWorkloadMath;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseProductionSupportItemRepository;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseTeamSetupRepository;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseSharedKpiLine;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseToolkitSnapshot;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.governance.api.dto.SupportRepositoryQuery;
import com.cmacgm.gbs.rst.api.governance.api.dto.SupportRepositoryRow;
import com.cmacgm.gbs.rst.api.governance.api.dto.SupportRepositoryView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.WorkingDaysService;
import com.cmacgm.gbs.rst.api.supportcategory.api.dto.SupportCategoryOption;
import com.cmacgm.gbs.rst.api.supportcategory.application.SupportCategoryService;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessInstance;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds Support Repository rows from APPROVED Exercises at Production Support activity grain.
 */
@Service
public class SupportRepositoryService {

    private final RstExerciseRepository exercises;
    private final ExerciseProductionSupportItemRepository supportItems;
    private final ExerciseTeamSetupRepository teamSetups;
    private final WorkingDaysService workingDaysService;
    private final SupportCategoryService supportCategories;
    private final ProcessInstanceRepository workflows;

    /**
     * @param exercises Exercise aggregate
     * @param supportItems production support inputs
     * @param teamSetups Team Setup used for Support FTE
     * @param workingDaysService working days for Support FTE
     * @param supportCategories Category lookup for dropdowns
     * @param workflows submission id for each Exercise
     */
    public SupportRepositoryService(
            RstExerciseRepository exercises,
            ExerciseProductionSupportItemRepository supportItems,
            ExerciseTeamSetupRepository teamSetups,
            WorkingDaysService workingDaysService,
            SupportCategoryService supportCategories,
            ProcessInstanceRepository workflows) {
        this.exercises = exercises;
        this.supportItems = supportItems;
        this.teamSetups = teamSetups;
        this.workingDaysService = workingDaysService;
        this.supportCategories = supportCategories;
        this.workflows = workflows;
    }

    /**
     * Lists APPROVED Production Support rows, newest validation first.
     * Summaries follow the filtered row set; Center / Domain / PL3 / Toolkit options come from
     * all APPROVED rows. Category options come from the database lookup.
     *
     * @param query field filters
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of filtered rows, summaries from all matches, and unfiltered dropdown options
     */
    @Transactional(readOnly = true)
    public SupportRepositoryView listApproved(
            SupportRepositoryQuery query, int page, int pageSize, String sort, String direction) {
        FilteredSupport rows = filteredRows(query);
        if (rows.source().isEmpty()) {
            return emptyView(page, pageSize);
        }
        List<SupportRepositoryRow> source = rows.source();
        List<SupportRepositoryRow> items = rows.items();
        SupportRepositoryMath.Summary summary = SupportRepositoryMath.summarize(items);
        PageResponse<SupportRepositoryRow> paged = PageResponse.ofList(
                GovernanceListSort.support(items, sort, direction), page, pageSize);
        List<SupportCategoryOption> categoryOptions = supportCategories.listActive();
        return new SupportRepositoryView(
                summary.totalSupportFte(),
                summary.topCategory(),
                summary.topCategoryFte(),
                summary.categorySummaries(),
                paged.items(),
                paged.page(),
                paged.pageSize(),
                paged.total(),
                paged.totalPages(),
                SupportRepositoryFilters.distinct(source, SupportRepositoryRow::center),
                SupportRepositoryFilters.distinct(source, SupportRepositoryRow::domain),
                SupportRepositoryFilters.distinct(source, SupportRepositoryRow::pl3),
                categoryOptions,
                SupportRepositoryFilters.distinct(source, SupportRepositoryRow::toolkit),
                SupportRepositoryFilters.distinctValues(source, SupportRepositoryRow::carriers),
                SupportRepositoryFilters.distinctValues(source, SupportRepositoryRow::sites),
                SupportRepositoryFilters.distinctValues(source, SupportRepositoryRow::customerCountries));
    }

    /**
     * Returns every filtered Support Repository row, ignoring pagination.
     *
     * @param query field filters
     * @return filtered rows
     */
    @Transactional(readOnly = true)
    public List<SupportRepositoryRow> listApprovedAll(
            SupportRepositoryQuery query, String sort, String direction) {
        return GovernanceListSort.support(filteredRows(query).items(), sort, direction);
    }

    private FilteredSupport filteredRows(SupportRepositoryQuery query) {
        List<RstExercise> approved = exercises.findApprovedSupportRepositoryExercises();
        if (approved.isEmpty()) {
            return new FilteredSupport(List.of(), List.of());
        }
        Map<UUID, List<ExerciseProductionSupportItem>> itemsByExercise = itemsByExercise(approved);
        Map<UUID, ExerciseTeamSetup> setups = setupsByExercise(approved);
        Map<UUID, UUID> submissionByExercise = submissionIdByExercise(approved);
        List<SupportRepositoryRow> source = new ArrayList<>();
        for (RstExercise exercise : approved) {
            source.addAll(rowsFor(
                    exercise,
                    itemsByExercise.getOrDefault(exercise.getId(), List.of()),
                    setups.get(exercise.getId()),
                    submissionByExercise.get(exercise.getId())));
        }
        source.sort(Comparator
                .comparing(SupportRepositoryRow::validatedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(SupportRepositoryRow::exerciseNo, Comparator.nullsLast(String::compareTo))
                .thenComparing(SupportRepositoryRow::standardCategory, Comparator.nullsLast(String::compareTo))
                .thenComparing(SupportRepositoryRow::activity, Comparator.nullsLast(String::compareTo)));
        List<SupportRepositoryRow> items = source.stream()
                .filter(row -> SupportRepositoryFilters.matches(row, query))
                .toList();
        return new FilteredSupport(source, items);
    }

    private record FilteredSupport(List<SupportRepositoryRow> source, List<SupportRepositoryRow> items) {
    }

    private Map<UUID, UUID> submissionIdByExercise(List<RstExercise> items) {
        List<UUID> exerciseIds = items.stream().map(RstExercise::getId).toList();
        Map<UUID, UUID> result = new HashMap<>();
        for (ProcessInstance workflow : workflows.findByExerciseIdIn(exerciseIds)) {
            result.put(workflow.getExerciseId(), workflow.getId());
        }
        return result;
    }

    private List<SupportRepositoryRow> rowsFor(
            RstExercise exercise,
            List<ExerciseProductionSupportItem> items,
            ExerciseTeamSetup setup,
            UUID submissionId) {
        if (items.isEmpty()) {
            return List.of();
        }
        ExerciseToolkitSnapshot snapshot = exercise.getToolkitSnapshot();
        String center = snapshot == null ? "" : snapshot.getCenter();
        String domain = snapshot == null ? "" : snapshot.getDomain();
        String pl1 = snapshot == null ? "" : snapshot.getPl1();
        String pl2 = snapshot == null ? "" : snapshot.getPl2();
        String pl3 = snapshot == null ? "" : snapshot.getPl3Name();
        String toolkit = snapshot == null ? "" : snapshot.getToolkitName();
        List<String> carriers = distinctScope(exercise.getSharedKpiLines(), ExerciseSharedKpiLine::getCarrier);
        List<String> sites = distinctScope(exercise.getSharedKpiLines(), ExerciseSharedKpiLine::getSite);
        List<String> customerCountries = CommaTokens.distinct(
                distinctScope(exercise.getSharedKpiLines(), ExerciseSharedKpiLine::getCustomerCountry));
        String sizingMonth = MonthKeys.formatYearMonth(exercise.getSizingMonth());
        String validatedDate = exercise.getValidatedAt() == null || center == null || center.isBlank()
                ? ""
                : CenterDates.civilDateTime(exercise.getValidatedAt(), center);
        BigDecimal workingDays = workingDaysService.workingDaysPerYear(exercise.getId());
        BigDecimal fteHours = SupportWorkloadMath.fteAnnualHours(setup, workingDays);
        List<SupportRepositoryRow> rows = new ArrayList<>();
        for (ExerciseProductionSupportItem item : items) {
            BigDecimal fte = SupportWorkloadMath.derive(item, workingDays, fteHours).supportFte();
            rows.add(new SupportRepositoryRow(
                    exercise.getExerciseCode(),
                    exercise.getId(),
                    submissionId,
                    center,
                    domain,
                    pl1,
                    pl2,
                    pl3,
                    toolkit,
                    carriers,
                    sites,
                    customerCountries,
                    item.getCategoryId(),
                    item.getCategory(),
                    item.getActivity(),
                    SupportRepositoryMath.frequencyLabel(item.getFrequencyCode()),
                    item.getVolume(),
                    item.getUnitOfMeasure(),
                    fte,
                    item.getComments() == null ? "" : item.getComments(),
                    sizingMonth == null ? "" : sizingMonth,
                    validatedDate));
        }
        return rows;
    }

    private static List<String> distinctScope(
            List<ExerciseSharedKpiLine> lines, Function<ExerciseSharedKpiLine, String> getter) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (ExerciseSharedKpiLine line : lines) {
            String value = getter.apply(line);
            if (value != null && !value.isBlank()) {
                values.add(value);
            }
        }
        return List.copyOf(values);
    }

    private Map<UUID, List<ExerciseProductionSupportItem>> itemsByExercise(List<RstExercise> approved) {
        List<UUID> exerciseIds = approved.stream().map(RstExercise::getId).toList();
        Map<UUID, List<ExerciseProductionSupportItem>> itemsByExercise = new HashMap<>();
        for (ExerciseProductionSupportItem item :
                supportItems.findByExerciseIdInAndDeletedFalse(exerciseIds)) {
            itemsByExercise.computeIfAbsent(item.getExerciseId(), ignored -> new ArrayList<>()).add(item);
        }
        return itemsByExercise;
    }

    private Map<UUID, ExerciseTeamSetup> setupsByExercise(List<RstExercise> approved) {
        List<UUID> exerciseIds = approved.stream().map(RstExercise::getId).toList();
        Map<UUID, ExerciseTeamSetup> setups = new HashMap<>();
        for (ExerciseTeamSetup setup : teamSetups.findAllById(exerciseIds)) {
            setups.put(setup.getExerciseId(), setup);
        }
        return setups;
    }

    private SupportRepositoryView emptyView(int page, int pageSize) {
        SupportRepositoryMath.Summary summary = SupportRepositoryMath.summarize(List.of());
        PageResponse<SupportRepositoryRow> paged = PageResponse.ofList(List.of(), page, pageSize);
        return new SupportRepositoryView(
                summary.totalSupportFte(),
                summary.topCategory(),
                summary.topCategoryFte(),
                summary.categorySummaries(),
                paged.items(),
                paged.page(),
                paged.pageSize(),
                paged.total(),
                paged.totalPages(),
                List.of(),
                List.of(),
                List.of(),
                supportCategories.listActive(),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }
}
