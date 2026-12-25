package com.cmacgm.gbs.rst.api.sourcedata.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.Assignment;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.DelegationItem;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.ExerciseItem;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.Section;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.ToolkitItem;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.Work;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Edge;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Hc;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Line;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Person;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Position;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Scope;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Seat;
import org.junit.jupiter.api.Test;

class SourceSwitchImpactTests {

    private static final String CENTER = "GBS INDIA";
    private static final Line LINE = new Line("CMA CGM", "MUMBAI", "FRANCE");
    private static final Work NO_WORK = new Work(List.of(), List.of(), List.of(), List.of());

    @Test
    void identicalSourcesChangeNothing() {
        Work work = new Work(
                List.of(toolkit(LINE)),
                List.of(exercise(null, null)),
                List.of(new DelegationItem("SUP", Set.of("SUPERVISOR"), "Sam", "A1", "Ann")),
                List.of(new Assignment("Finance", "D1"), new Assignment("Finance", "M1")));

        List<Section> sections = new SourceSwitchImpact(timesheet(), timesheet()).sections(work);

        assertThat(sections).allSatisfy(section -> {
            assertThat(section.rows()).isEmpty();
            assertThat(section.attention()).isZero();
        });
    }

    @Test
    void toolkitReportsMissingLinesAndHcMeasuredOnTheNewSource() {
        SourceView next = myHr(people(), seats(), edges(), new Hc(null, "P1", LINE, new BigDecimal("8")));
        Line gone = new Line("ANL", "MUMBAI", "FRANCE");

        Section hc = section(timesheet(), next, "toolkits",
                new Work(List.of(toolkit(LINE)), List.of(), List.of(), List.of()));
        Section missing = section(timesheet(gone), next, "toolkits",
                new Work(List.of(toolkit(LINE, gone)), List.of(), List.of(), List.of()));

        assertThat(hc.attention()).isZero();
        assertThat(hc.rows().getFirst()).contains("OK", "Delivery HC changes", "5.00", "8.00");
        assertThat(missing.attention()).isEqualTo(1);
        assertThat(missing.rows().getFirst()).contains("KPI lines missing", "1 / 2");
    }

    @Test
    void myHrToolkitIsOutOfScopeWhenThePositionIsNoLongerASupervisor() {
        List<Seat> seats = List.of(seat("S1", "Sam", "SUP", "AGENT"));
        SourceView next = new SourceView(
                CENTER, true, people(), seats, List.of(), List.of(new Position("SUP", "AGENT", CENTER)), List.of(),
                List.of(new Scope(null, "P1")), Set.of("Finance"), List.of(new Hc(null, "P1", LINE, BigDecimal.ONE)));

        Section section = section(timesheet(), next, "toolkits",
                new Work(List.of(toolkit(LINE)), List.of(), List.of(), List.of()));

        assertThat(section.attention()).isEqualTo(1);
        assertThat(section.rows().getFirst()).contains("Out of scope");
    }

    @Test
    void aProblemThatExistsTodayIsListedButNotCounted() {
        Line gone = new Line("ANL", "MUMBAI", "FRANCE");

        Section section = section(timesheet(), timesheet(), "toolkits",
                new Work(List.of(toolkit(gone)), List.of(), List.of(), List.of()));

        assertThat(section.rows()).hasSize(1);
        assertThat(section.attention()).isZero();
    }

    @Test
    void peopleRolesAndSupervisorsAreCompared() {
        List<Person> people = List.of(new Person("s1", "Sam"), new Person("A2", "Bob"), new Person("N1", "New"));
        List<Seat> seats = List.of(
                seat("S1", "Sam", "SUP", "SUPERVISOR"), seat("S1", "Sam", "SUP", "SR_MANAGER"),
                seat("A2", "Bob", "AG2", "AGENT"));
        SourceView next = myHr(people, seats, List.of(), new Hc(null, "P1", LINE, BigDecimal.ONE));
        SourceSwitchImpact impact = new SourceSwitchImpact(timesheet(), next);

        assertThat(impact.newPeople()).isEqualTo(1);
        assertThat(section(timesheet(), next, "lostAccess", NO_WORK).rows())
                .extracting(List::getFirst).containsExactly("A1", "D1", "M1");
        Section roles = section(timesheet(), next, "roles", NO_WORK);
        assertThat(roles.rows()).singleElement()
                .satisfies(row -> assertThat(row).contains("S1", "Supervisor", "Sr Manager, Supervisor"));
        Section supervisors = section(timesheet(), next, "supervisors", NO_WORK);
        assertThat(supervisors.attention()).isEqualTo(1);
        assertThat(supervisors.rows()).singleElement()
                .satisfies(row -> assertThat(row).containsExactly("A2", "Bob", "SUP Sam", "—"));
        assertThat(section(timesheet(), next, "managers", NO_WORK).rows()).singleElement()
                .satisfies(row -> assertThat(row).containsExactly("SUP Sam", "MGR Mia", "—"));
    }

    @Test
    void openWorkListsOnlyWhatTheSwitchBreaks() {
        SourceView next = myHr(
                List.of(new Person("S1", "Sam")), List.of(seat("S1", "Sam", "SUP", "SUPERVISOR")), List.of(),
                new Hc(null, "P1", LINE, BigDecimal.ONE));
        Work work = new Work(
                List.of(),
                List.of(exercise(null, null), exercise("SR_MANAGER", "MGR"), exercise("DOMAIN_HEAD", "D1")),
                List.of(
                        new DelegationItem("SUP", Set.of("SUPERVISOR"), "Sam", "A1", "Ann"),
                        new DelegationItem("OTHER", Set.of("SUPERVISOR"), "Zed", "Z1", "Zoe")),
                List.of(new Assignment("finance ", "D1")));

        Section section = section(timesheet(), next, "work", work);

        assertThat(section.attention()).isEqualTo(4);
        assertThat(section.rows()).extracting(List::getLast).containsExactly(
                "The Supervisor position has no manager, so it cannot be submitted. "
                        + "No Domain Head is available for Finance.",
                "Nobody can approve at the Manager step. No Domain Head is available for Finance.",
                "Nobody can approve at the Domain Head step.",
                "The delegate is not in the source.");
    }

    @Test
    void centerRolesReportVacantKeysAndNewDomains() {
        SourceView next = new SourceView(
                CENTER, true, List.of(new Person("S1", "Sam")), List.of(), List.of(), List.of(), List.of(),
                List.of(), Set.of("FINANCE", "Logistics"), List.of());

        Section section = section(timesheet(), next, "centerRoles", new Work(
                List.of(), List.of(), List.of(), List.of(new Assignment("Finance", "D1"), new Assignment(null, "MGR"))));

        assertThat(section.attention()).isEqualTo(3);
        assertThat(section.rows()).extracting(List::getLast).containsExactly(
                "Nobody holds it", "Nobody holds it", "New Domain without a Domain Head");
    }

    @Test
    void aDomainHeadNamedByTheDailyFileKeepsThePosition() {
        SourceView now = myHr(people(), List.of(seat("D1", "Dan", "DHP", "SR_MANAGER")), edges(),
                new Hc(null, "P1", LINE, BigDecimal.ONE));
        SourceView next = timesheet(List.of(seat("D1", "Dan", "DHP", "DOMAIN_HEAD")));
        Work work = new Work(
                List.of(), List.of(exercise("DOMAIN_HEAD", "DHP")), List.of(),
                List.of(new Assignment("Finance", "DHP")));

        assertThat(section(now, next, "centerRoles", work).rows()).isEmpty();
        assertThat(section(now, next, "work", work).rows()).isEmpty();
        assertThat(section(now, next, "roles", work).rows())
                .filteredOn(row -> "D1".equals(row.getFirst())).singleElement()
                .satisfies(row -> assertThat(row).contains("Domain Head, Sr Manager", "Domain Head"));
    }

    private static Section section(SourceView now, SourceView next, String key, Work work) {
        return new SourceSwitchImpact(now, next).sections(work).stream()
                .filter(section -> key.equals(section.key())).findFirst().orElseThrow();
    }

    private static SourceView timesheet(Line... extra) {
        return timesheet(List.of(), extra);
    }

    private static SourceView timesheet(List<Seat> fileHeads, Line... extra) {
        List<Hc> hc = new ArrayList<>(List.of(
                new Hc("SUP", "P1", LINE, new BigDecimal("5")), new Hc("OTHER", "P1", LINE, new BigDecimal("3"))));
        for (Line line : extra) {
            hc.add(new Hc("SUP", "P1", line, BigDecimal.ONE));
        }
        return new SourceView(
                CENTER, false, people(), seats(), fileHeads, positions(), edges(),
                List.of(new Scope("SUP", "P1")), Set.of("Finance"), hc);
    }

    private static SourceView myHr(List<Person> people, List<Seat> seats, List<Edge> edges, Hc hc) {
        return new SourceView(
                CENTER, true, people, seats, List.of(), positions(), edges, List.of(new Scope(null, "P1")),
                Set.of("FINANCE"), List.of(hc));
    }

    private static List<Person> people() {
        return List.of(new Person("A1", "Ann"), new Person("A2", "Bob"), new Person("D1", "Dan"),
                new Person("M1", "Mia"), new Person("S1", "Sam"));
    }

    private static List<Seat> seats() {
        return List.of(
                seat("A1", "Ann", "AG1", "AGENT"), seat("A2", "Bob", "AG2", "AGENT"),
                seat("S1", "Sam", "SUP", "SUPERVISOR"), seat("M1", "Mia", "MGR", "SR_MANAGER"),
                seat("D1", "Dan", "DHP", "DOMAIN_HEAD"));
    }

    private static List<Position> positions() {
        return List.of(
                new Position("AG1", "AGENT", CENTER), new Position("AG2", "AGENT", CENTER),
                new Position("SUP", "SUPERVISOR", CENTER), new Position("MGR", "SR_MANAGER", CENTER));
    }

    private static List<Edge> edges() {
        return List.of(
                new Edge("AG1", "AGENT", "SUP"), new Edge("AG2", "AGENT", "SUP"),
                new Edge("SUP", "SUPERVISOR", "MGR"));
    }

    private static Seat seat(String ccgid, String name, String position, String role) {
        return new Seat(ccgid, name, CENTER, position, role);
    }

    private static ToolkitItem toolkit(Line... lines) {
        return new ToolkitItem("Invoices", true, "SUP", "P1", "Invoice", List.of(lines));
    }

    private static ExerciseItem exercise(String role, String key) {
        return new ExerciseItem("EX-1", "Invoices", "S1", "SUP", "Finance", role, key);
    }
}
