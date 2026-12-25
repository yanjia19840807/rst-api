package com.cmacgm.gbs.rst.api.sourcedata.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadConfigService;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Line;

/**
 * Compares the current and the next source of one Center and keeps only what changes
 * someone's work. {@code attention} counts problems the switch creates; a problem that
 * already exists today is not counted again.
 */
public final class SourceSwitchImpact {

    private static final String NONE = "—";

    private final SourceView now;
    private final SourceView next;

    /**
     * @param now source the Center reads today
     * @param next pending source
     */
    public SourceSwitchImpact(SourceView now, SourceView next) {
        this.now = now;
        this.next = next;
    }

    /**
     * @param work Toolkits, open work, and Center Roles of the Center
     * @return every section, including empty ones
     */
    public List<Section> sections(Work work) {
        return List.of(
                toolkits(work.toolkits()),
                openWork(work),
                centerRoles(work.assignments()),
                lostAccess(work.assignments()),
                roles(work.assignments()),
                supervisors(),
                managers());
    }

    /**
     * @return people who are only in the next source
     */
    public int newPeople() {
        return (int) next.people().keySet().stream().filter(ccgid -> !now.hasPerson(ccgid)).count();
    }

    private Section toolkits(List<ToolkitItem> toolkits) {
        List<List<String>> rows = new ArrayList<>();
        int attention = 0;
        for (ToolkitItem item : toolkits) {
            ToolkitState before = state(now, item);
            ToolkitState after = state(next, item);
            boolean sameHc = before.hc().compareTo(after.hc()) == 0;
            if (after.problem() == null && before.problem() == null && sameHc) {
                continue;
            }
            if (after.problem() != null && !after.problem().equals(before.problem())) {
                attention++;
            }
            rows.add(List.of(
                    item.name(),
                    item.enabled() ? "Yes" : "No",
                    next.describe(item.supervisorPositionId()),
                    item.pl3(),
                    before.problem() == null ? "OK" : before.problem(),
                    after.problem() != null ? after.problem() : sameHc ? "OK" : "Delivery HC changes",
                    after.missing() + " / " + item.lines().size(),
                    number(before.hc()),
                    after.problem() == null ? number(after.hc()) : NONE));
        }
        return new Section(
                "toolkits",
                "Toolkits",
                "Out of scope: the Supervisor cannot manage it and Agents cannot use it. "
                        + "KPI lines missing: a new Exercise cannot be created until the lines are updated.",
                List.of("Toolkit", "Enabled", "Supervisor after switch", "PL3", "Now", "After switch",
                        "Missing KPI lines", "Delivery HC now", "Delivery HC after"),
                rows,
                attention);
    }

    private static ToolkitState state(SourceView view, ToolkitItem item) {
        BigDecimal total = BigDecimal.ZERO;
        int missing = 0;
        for (Line line : item.lines()) {
            BigDecimal hc = view.hcOf(item.supervisorPositionId(), item.pl3Code(), line);
            if (hc == null) {
                missing++;
            } else {
                total = total.add(hc);
            }
        }
        String problem = !view.inScope(item.supervisorPositionId(), item.pl3Code())
                ? "Out of scope"
                : missing > 0 ? "KPI lines missing" : null;
        return new ToolkitState(problem, missing, total);
    }

    private Section openWork(Work work) {
        List<List<String>> rows = new ArrayList<>();
        for (ExerciseItem item : work.exercises()) {
            addWork(rows, item.waitingRole() == null ? "Exercise" : "Approval", item.code() + " " + item.toolkit(),
                    item.ownerCcgid(), exerciseIssues(now, item, work.assignments()),
                    exerciseIssues(next, item, work.assignments()));
        }
        for (DelegationItem item : work.delegations()) {
            if (now.hasPosition(item.positionId()) || next.hasPosition(item.positionId())) {
                addWork(rows, "Delegation", item.positionId() + " → " + item.delegateName(),
                        item.delegatorName(), delegationIssues(now, item, work.assignments()),
                        delegationIssues(next, item, work.assignments()));
            }
        }
        return new Section(
                "work",
                "Work in progress",
                "Unfinished Exercises, pending approvals, and open delegations that lose a person or a position.",
                List.of("Type", "Item", "Owner", "Problem after switch"),
                rows,
                rows.size());
    }

    private static void addWork(
            List<List<String>> rows, String type, String item, String owner, Set<String> before, Set<String> after) {
        Set<String> added = new LinkedHashSet<>(after);
        added.removeAll(before);
        if (!added.isEmpty()) {
            rows.add(List.of(type, item, owner == null ? "" : owner, String.join(" ", added)));
        }
    }

    private static Set<String> exerciseIssues(
            SourceView view, ExerciseItem item, List<Assignment> assignments) {
        Set<String> issues = new LinkedHashSet<>();
        if (!view.hasPerson(item.ownerCcgid())) {
            issues.add("The owner is not in the source.");
        }
        if (item.waitingRole() == null) {
            String manager = view.managerOf(item.supervisorPositionId());
            if (manager == null) {
                issues.add("The Supervisor position has no manager, so it cannot be submitted.");
            } else if (!view.hasOccupant(manager, null)) {
                issues.add("The manager position is vacant.");
            }
        } else if (SourceView.SR_MANAGER.equals(item.waitingRole())
                && !view.hasOccupant(item.waitingPositionId(), SourceView.SR_MANAGER)) {
            issues.add("Nobody can approve at the Manager step.");
        } else if (SourceView.DOMAIN_HEAD.equals(item.waitingRole()) && view.assigned(item.waitingPositionId()).isEmpty()) {
            issues.add("Nobody can approve at the Domain Head step.");
        }
        boolean needsDomainHead = item.waitingRole() == null || SourceView.SR_MANAGER.equals(item.waitingRole());
        if (needsDomainHead && !configured(view, assignments, item.domain())) {
            issues.add("No Domain Head is available for " + item.domain() + ".");
        }
        return issues;
    }

    private static Set<String> delegationIssues(
            SourceView view, DelegationItem item, List<Assignment> assignments) {
        Set<String> issues = new LinkedHashSet<>();
        Set<String> roles = new TreeSet<>(view.rolesOf(item.positionId()));
        assignments.stream()
                .filter(row -> row.key().equals(item.positionId()))
                .forEach(row -> roles.add(row.role()));
        if (!view.hasPosition(item.positionId())) {
            issues.add("The position is not in the source.");
        } else if (roles.isEmpty()) {
            issues.add("The position has no role.");
        } else if (item.roles().stream().noneMatch(roles::contains)) {
            issues.add("The position has a different role.");
        }
        if (!view.hasPerson(item.delegateCcgid())) {
            issues.add("The delegate is not in the source.");
        }
        return issues;
    }

    private Section centerRoles(List<Assignment> assignments) {
        List<List<String>> rows = new ArrayList<>();
        int attention = 0;
        for (Assignment item : assignments) {
            Map<String, String> before = now.assigned(item.key());
            Map<String, String> after = next.assigned(item.key());
            if (before.keySet().equals(after.keySet())) {
                continue;
            }
            if (after.isEmpty()) {
                attention++;
            }
            rows.add(List.of(
                    item.domain() == null ? "Local Transformation Head" : "Domain Head",
                    item.domain() == null ? "" : item.domain(),
                    item.key(),
                    names(before),
                    names(after),
                    after.isEmpty() ? "Nobody holds it" : "Different person"));
        }
        for (String domain : next.domains()) {
            boolean stored = assignments.stream().anyMatch(item -> sameDomain(item.domain(), domain));
            boolean known = now.domains().stream().anyMatch(item -> sameDomain(item, domain));
            if (!stored && !known) {
                attention++;
                rows.add(List.of("Domain Head", domain, "", NONE, NONE, "New Domain without a Domain Head"));
            }
        }
        return new Section(
                "centerRoles",
                "Center Roles",
                "Domain Head and Local Transformation Head positions that resolve to someone else or to nobody.",
                List.of("Role", "Domain", "Position", "Now", "After switch", "Result"),
                rows,
                attention);
    }

    private static boolean configured(SourceView view, List<Assignment> assignments, String domain) {
        return assignments.stream()
                .anyMatch(item -> sameDomain(item.domain(), domain) && !view.assigned(item.key()).isEmpty());
    }

    private static boolean sameDomain(String left, String right) {
        return left != null && right != null
                && DomainHeadConfigService.domainKey(left).equals(DomainHeadConfigService.domainKey(right));
    }

    private Section lostAccess(List<Assignment> assignments) {
        Map<String, Set<String>> configured = configuredRoles(now, assignments);
        List<List<String>> rows = now.people().entrySet().stream()
                .filter(person -> !next.hasPerson(person.getKey()))
                .map(person -> List.of(
                        person.getKey(),
                        text(person.getValue()),
                        roleLabels(loginRoles(now, configured, person.getKey())),
                        String.join(", ", now.positionsOf(person.getKey()))))
                .toList();
        return new Section(
                "lostAccess",
                "People who lose access",
                "They are in the current source only. An SSO role such as Admin or Governance is not affected.",
                List.of("CCGID", "Name", "Role now", "Position now"),
                rows,
                rows.size());
    }

    private Section roles(List<Assignment> assignments) {
        Map<String, Set<String>> configuredNow = configuredRoles(now, assignments);
        Map<String, Set<String>> configuredNext = configuredRoles(next, assignments);
        List<List<String>> rows = new ArrayList<>();
        int attention = 0;
        for (Map.Entry<String, String> person : now.people().entrySet()) {
            String ccgid = person.getKey();
            if (!next.hasPerson(ccgid)) {
                continue;
            }
            Set<String> before = loginRoles(now, configuredNow, ccgid);
            Set<String> after = loginRoles(next, configuredNext, ccgid);
            Set<String> positionsBefore = now.positionsOf(ccgid);
            Set<String> positionsAfter = next.positionsOf(ccgid);
            boolean roleChanged = !before.equals(after);
            if (!roleChanged && positionsBefore.equals(positionsAfter)) {
                continue;
            }
            if (roleChanged) {
                attention++;
            }
            rows.add(List.of(
                    ccgid,
                    text(person.getValue()),
                    roleLabels(before),
                    roleLabels(after),
                    String.join(", ", positionsBefore),
                    String.join(", ", positionsAfter)));
        }
        rows.sort(Comparator.comparing((List<String> row) -> row.get(2).equals(row.get(3))));
        return new Section(
                "roles",
                "Role or position changes",
                "Menus and permissions follow the role. Toolkits and delegations follow the position.",
                List.of("CCGID", "Name", "Role now", "Role after", "Position now", "Position after"),
                rows,
                attention);
    }

    /** Roles Center Roles gives each person it resolves to in this source. */
    private static Map<String, Set<String>> configuredRoles(SourceView view, List<Assignment> assignments) {
        Map<String, Set<String>> roles = new HashMap<>();
        for (Assignment item : assignments) {
            view.assigned(item.key()).keySet().forEach(ccgid -> roles
                    .computeIfAbsent(ccgid, ignored -> new TreeSet<>())
                    .add(item.role()));
        }
        return roles;
    }

    /** Roles the person signs in with. Someone with no other role is an Agent. */
    private static Set<String> loginRoles(
            SourceView view, Map<String, Set<String>> configured, String ccgid) {
        Set<String> roles = new TreeSet<>(view.managementRoles(ccgid));
        roles.addAll(configured.getOrDefault(ccgid, Set.of()));
        return roles.isEmpty() ? Set.of(SourceView.AGENT) : roles;
    }

    private Section supervisors() {
        List<List<String>> rows = new ArrayList<>();
        int attention = 0;
        for (Map.Entry<String, String> person : now.people().entrySet()) {
            String ccgid = person.getKey();
            if (!now.isAgent(ccgid) || !next.isAgent(ccgid)) {
                continue;
            }
            Set<String> before = now.supervisorsOfAgent(ccgid);
            Set<String> after = next.supervisorsOfAgent(ccgid);
            if (before.equals(after)) {
                continue;
            }
            if (after.isEmpty()) {
                attention++;
            }
            rows.add(List.of(ccgid, text(person.getValue()), describe(now, before), describe(next, after)));
        }
        return new Section(
                "supervisors",
                "Agents with a different Supervisor",
                "These Agents see the Toolkits of the new Supervisor. Without a Supervisor they see none.",
                List.of("CCGID", "Name", "Supervisor now", "Supervisor after"),
                rows,
                attention);
    }

    private Section managers() {
        List<List<String>> rows = new ArrayList<>();
        int attention = 0;
        for (String position : now.positionIds().stream().sorted().toList()) {
            if (!now.rolesOf(position).contains(SourceView.SUPERVISOR)
                    || !next.rolesOf(position).contains(SourceView.SUPERVISOR)) {
                continue;
            }
            String before = now.managerOf(position);
            String after = next.managerOf(position);
            if (Objects.equals(before, after)) {
                continue;
            }
            if (after == null) {
                attention++;
            }
            rows.add(List.of(
                    next.describe(position),
                    before == null ? NONE : now.describe(before),
                    after == null ? NONE : next.describe(after)));
        }
        return new Section(
                "managers",
                "Supervisors with a different manager",
                "New submissions go to the new manager. Without a manager an Exercise cannot be submitted.",
                List.of("Supervisor position", "Manager now", "Manager after"),
                rows,
                attention);
    }

    private static String describe(SourceView view, Set<String> positions) {
        return positions.isEmpty()
                ? NONE
                : positions.stream().map(view::describe).collect(Collectors.joining("; "));
    }

    private static String names(Map<String, String> people) {
        return people.isEmpty() ? NONE : String.join(", ", people.values());
    }

    private static String roleLabels(Set<String> roles) {
        return roles.stream()
                .map(role -> switch (role) {
                    case SourceView.AGENT -> "Agent";
                    case SourceView.SUPERVISOR -> "Supervisor";
                    case SourceView.SR_MANAGER -> "Sr Manager";
                    case SourceView.DOMAIN_HEAD -> "Domain Head";
                    case SourceView.LTH -> "Local Transformation Head";
                    default -> role;
                })
                .collect(Collectors.joining(", "));
    }

    private static String number(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private record ToolkitState(String problem, int missing, BigDecimal hc) {
    }

    /**
     * @param key stable section key
     * @param title heading
     * @param note what the rows mean
     * @param columns column headings
     * @param rows one list per row, same order as the columns
     * @param attention problems the switch creates
     */
    public record Section(
            String key, String title, String note, List<String> columns, List<List<String>> rows, int attention) {
    }

    public record ToolkitItem(
            String name,
            boolean enabled,
            String supervisorPositionId,
            String pl3Code,
            String pl3Name,
            List<Line> lines) {
        String pl3() {
            return pl3Name == null || pl3Name.isBlank() ? pl3Code : pl3Code + " " + pl3Name;
        }
    }

    /**
     * @param waitingRole review step that is pending, or null while the Supervisor still edits it
     * @param waitingPositionId position that must decide, or null
     */
    public record ExerciseItem(
            String code,
            String toolkit,
            String ownerCcgid,
            String supervisorPositionId,
            String domain,
            String waitingRole,
            String waitingPositionId) {
    }

    public record DelegationItem(
            String positionId, Set<String> roles, String delegatorName, String delegateCcgid, String delegateName) {
    }

    /**
     * @param domain Domain, or null for the Local Transformation Head
     * @param key position or CCGID stored in Center Roles
     */
    public record Assignment(String domain, String key) {
        String role() {
            return domain == null ? SourceView.LTH : SourceView.DOMAIN_HEAD;
        }
    }

    public record Work(
            List<ToolkitItem> toolkits,
            List<ExerciseItem> exercises,
            List<DelegationItem> delegations,
            List<Assignment> assignments) {
    }
}
