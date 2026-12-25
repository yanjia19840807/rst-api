package com.cmacgm.gbs.rst.api.sourcedata.application;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * One source of one Center as the switch preview sees it. The rules match the
 * business reads: Timesheet scope and HC belong to a Supervisor position, while MyHR
 * + SKPI scope and HC belong to the whole Center. Stored Domain Head and Local
 * Transformation Head seats are left out, because Center Roles rebuilds them after a
 * switch. Domain Heads named by the Daily file are passed in separately and stay.
 */
public final class SourceView {

    static final String AGENT = "AGENT";
    static final String SUPERVISOR = "SUPERVISOR";
    static final String SR_MANAGER = "SR_MANAGER";
    static final String DOMAIN_HEAD = "DOMAIN_HEAD";
    static final String LTH = "LOCAL_TRANSFORMATION_HEAD";
    private static final Set<String> CONFIGURED_ROLES = Set.of(DOMAIN_HEAD, LTH);

    private final boolean centerWide;
    private final String center;
    private final Map<String, String> people = new LinkedHashMap<>();
    private final Map<String, List<Seat>> seatsByPerson = new HashMap<>();
    private final Map<String, List<Seat>> seatsByPosition = new HashMap<>();
    private final Map<String, Set<String>> rolesByPosition = new HashMap<>();
    private final Map<String, List<Edge>> edges = new HashMap<>();
    private final Set<String> scopes = new LinkedHashSet<>();
    private final Set<String> domains;
    private final Map<String, BigDecimal> hc = new HashMap<>();

    /**
     * @param center GBS center
     * @param centerWide true for MyHR + SKPI, where scope and HC have no Supervisor
     * @param people people of the Center
     * @param seats occupied seats of every Center
     * @param fileHeads Domain Heads named by the Daily file, empty for MyHR
     * @param positions positions of every Center
     * @param edges reporting lines
     * @param scopes processes; the Supervisor position is ignored when center-wide
     * @param domains Domains of the Center
     * @param hc Delivery HC; the Supervisor position is ignored when center-wide
     */
    public SourceView(
            String center,
            boolean centerWide,
            List<Person> people,
            List<Seat> seats,
            List<Seat> fileHeads,
            List<Position> positions,
            List<Edge> edges,
            List<Scope> scopes,
            Collection<String> domains,
            List<Hc> hc) {
        this.center = center;
        this.centerWide = centerWide;
        this.domains = new TreeSet<>(domains);
        people.forEach(person -> this.people.put(id(person.ccgid()), person.name()));
        for (Seat seat : seats) {
            if (seat.positionId() != null && !CONFIGURED_ROLES.contains(seat.roleType())) {
                addSeat(seat);
            }
        }
        for (Seat seat : fileHeads) {
            addSeat(seat);
            rolesByPosition.computeIfAbsent(seat.positionId(), ignored -> new TreeSet<>()).add(DOMAIN_HEAD);
        }
        for (Position position : positions) {
            if (!center.equals(position.center()) || CONFIGURED_ROLES.contains(position.roleType())) {
                continue;
            }
            Set<String> roles = rolesByPosition.computeIfAbsent(
                    position.positionId(), ignored -> new TreeSet<>());
            if (position.roleType() != null && !position.roleType().isBlank()) {
                roles.add(position.roleType());
            }
        }
        edges.forEach(edge ->
                this.edges.computeIfAbsent(edge.positionId(), ignored -> new ArrayList<>()).add(edge));
        scopes.forEach(scope -> this.scopes.add(scopeKey(scope.supervisorPositionId(), scope.pl3Code())));
        for (Hc row : hc) {
            this.hc.merge(
                    scopeKey(row.supervisorPositionId(), row.pl3Code()) + '\u0001' + row.line(),
                    row.hc() == null ? BigDecimal.ZERO : row.hc(),
                    BigDecimal::add);
        }
    }

    private void addSeat(Seat seat) {
        seatsByPosition.computeIfAbsent(seat.positionId(), ignored -> new ArrayList<>()).add(seat);
        if (center.equals(seat.center())) {
            seatsByPerson.computeIfAbsent(id(seat.ccgid()), ignored -> new ArrayList<>()).add(seat);
        }
    }

    Map<String, String> people() {
        return people;
    }

    Set<String> domains() {
        return domains;
    }

    Set<String> positionIds() {
        return rolesByPosition.keySet();
    }

    boolean hasPerson(String ccgid) {
        return ccgid != null && people.containsKey(id(ccgid));
    }

    /** Management roles of the person's seats, without the ones Center Roles adds. */
    Set<String> managementRoles(String ccgid) {
        Set<String> roles = new TreeSet<>();
        for (Seat seat : seatsOf(ccgid)) {
            if (Set.of(SUPERVISOR, SR_MANAGER, DOMAIN_HEAD).contains(seat.roleType())) {
                roles.add(seat.roleType());
            }
        }
        return roles;
    }

    List<Seat> seatsOf(String ccgid) {
        return ccgid == null ? List.of() : seatsByPerson.getOrDefault(id(ccgid), List.of());
    }

    Set<String> positionsOf(String ccgid) {
        Set<String> ids = new TreeSet<>();
        seatsOf(ccgid).forEach(seat -> ids.add(seat.positionId()));
        return ids;
    }

    /** Supervisor positions the person reports to as an Agent. */
    Set<String> supervisorsOfAgent(String ccgid) {
        Set<String> ids = new TreeSet<>();
        for (Seat seat : seatsOf(ccgid)) {
            if (!AGENT.equals(seat.roleType())) {
                continue;
            }
            edges.getOrDefault(seat.positionId(), List.of()).stream()
                    .filter(edge -> AGENT.equals(edge.roleType()))
                    .forEach(edge -> ids.add(edge.parentPositionId()));
        }
        return ids;
    }

    boolean isAgent(String ccgid) {
        return seatsOf(ccgid).stream().anyMatch(seat -> AGENT.equals(seat.roleType()));
    }

    Set<String> rolesOf(String positionId) {
        return positionId == null ? Set.of() : rolesByPosition.getOrDefault(positionId, Set.of());
    }

    boolean hasPosition(String positionId) {
        return positionId != null && rolesByPosition.containsKey(positionId);
    }

    /** Manager position an Exercise goes to, or null when there is none or more than one. */
    String managerOf(String supervisorPositionId) {
        List<Edge> all = edges.getOrDefault(supervisorPositionId, List.of());
        List<Edge> supervisor = all.stream().filter(edge -> SUPERVISOR.equals(edge.roleType())).toList();
        List<Edge> chosen = supervisor.isEmpty() ? all : supervisor;
        return chosen.size() == 1 ? chosen.getFirst().parentPositionId() : null;
    }

    boolean hasOccupant(String positionId, String roleType) {
        return positionId != null && seatsByPosition.getOrDefault(positionId, List.of()).stream()
                .anyMatch(seat -> roleType == null || roleType.equals(seat.roleType()));
    }

    /** Position with everyone who holds it. */
    String describe(String positionId) {
        if (positionId == null) {
            return "";
        }
        Set<String> names = new LinkedHashSet<>();
        seatsByPosition.getOrDefault(positionId, List.of()).forEach(seat -> names.add(nameOf(seat)));
        return positionId + (names.isEmpty() ? " (vacant)" : " " + String.join(", ", names));
    }

    /** People a Center Roles key resolves to. The key is a position or a CCGID. */
    Map<String, String> assigned(String key) {
        Map<String, String> found = new LinkedHashMap<>();
        if (key == null || key.isBlank()) {
            return found;
        }
        String trimmed = key.trim();
        for (Seat seat : seatsByPosition.getOrDefault(trimmed, List.of())) {
            if (center.equals(seat.center())) {
                found.put(id(seat.ccgid()), nameOf(seat));
            }
        }
        if (found.isEmpty() && hasPerson(trimmed)) {
            String name = people.get(id(trimmed));
            found.put(id(trimmed), name == null || name.isBlank() ? id(trimmed) : name);
        }
        return found;
    }

    boolean inScope(String supervisorPositionId, String pl3Code) {
        return scopes.contains(scopeKey(supervisorPositionId, pl3Code))
                && (!centerWide || rolesOf(supervisorPositionId).contains(SUPERVISOR));
    }

    /** Delivery HC of one Shared KPI line, or null when the source has no such line. */
    BigDecimal hcOf(String supervisorPositionId, String pl3Code, Line line) {
        return hc.get(scopeKey(supervisorPositionId, pl3Code) + '\u0001' + line);
    }

    private String scopeKey(String supervisorPositionId, String pl3Code) {
        return centerWide ? pl3Code : supervisorPositionId + '\u0001' + pl3Code;
    }

    private static String nameOf(Seat seat) {
        return seat.name() == null || seat.name().isBlank() ? seat.ccgid() : seat.name();
    }

    private static String id(String ccgid) {
        return ccgid.trim().toUpperCase(Locale.ROOT);
    }

    public record Person(String ccgid, String name) {
    }

    public record Seat(String ccgid, String name, String center, String positionId, String roleType) {
    }

    public record Position(String positionId, String roleType, String center) {
    }

    public record Edge(String positionId, String roleType, String parentPositionId) {
    }

    public record Scope(String supervisorPositionId, String pl3Code) {
    }

    public record Line(String carrier, String site, String customerCountry) {
    }

    public record Hc(String supervisorPositionId, String pl3Code, Line line, BigDecimal hc) {
    }
}
