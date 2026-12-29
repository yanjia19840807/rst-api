package com.cmacgm.gbs.rst.api.delegation.application;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.common.time.CenterZones;
import com.cmacgm.gbs.rst.api.delegation.api.dto.AssignDelegationRequest;
import com.cmacgm.gbs.rst.api.delegation.api.dto.CreateDelegationRequest;
import com.cmacgm.gbs.rst.api.delegation.api.dto.DelegationCandidateView;
import com.cmacgm.gbs.rst.api.delegation.api.dto.DelegationView;
import com.cmacgm.gbs.rst.api.delegation.api.dto.PositionAssignmentView;
import com.cmacgm.gbs.rst.api.delegation.domain.Delegation;
import com.cmacgm.gbs.rst.api.delegation.domain.DelegationStatus;
import com.cmacgm.gbs.rst.api.delegation.persistence.DelegationRepository;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.workforce.LoginPositions;
import com.cmacgm.gbs.rst.api.workforce.SourceCopy;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grant, revoke, list, and activate identity delegations.
 */
@Service
public class DelegationService {

    private static final List<DelegationStatus> OPEN =
            List.of(DelegationStatus.PENDING, DelegationStatus.ACTIVE);

    private static final DateTimeFormatter AUDIT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm VV");

    private final DelegationRepository delegations;
    private final WorkforceRead workforce;
    private final AuditRecorder audits;
    private final Clock clock;

    /**
     * @param delegations store
     * @param timesheet person names
     * @param audits create / revoke audit trail
     * @param clock time
     */
    public DelegationService(
            DelegationRepository delegations,
            WorkforceRead workforce,
            AuditRecorder audits,
            Clock clock) {
        this.delegations = delegations;
        this.workforce = workforce;
        this.audits = audits;
        this.clock = clock;
    }

    /**
     * A authorizes B.
     *
     * @param principal real signed-in user (must not already be acting)
     * @param request payload
     * @return created row
     */
    @Transactional
    public List<DelegationView> create(RstPrincipal principal, CreateDelegationRequest request) {
        requireGrantor(principal);
        List<String> positions = ownPositionIds(principal);
        if (positions.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "delegation-not-own-position",
                    "You have no position to delegate.");
        }
        List<String> delegable = withRoles(positions);
        if (delegable.isEmpty()) {
            throw positionWithoutRole();
        }
        return coverPositions(
                principal,
                delegable,
                request.delegateCcgids(),
                request.validFrom(),
                request.validUntil(),
                null);
    }

    /**
     * Covers the selected position and every other in-scope position held by the same occupant.
     * Supervisor sees every role under them. Sr Manager sees Supervisor and Agent roles under them.
     * Domain Head and LTH see every position in their Center, including Agent. A position that
     * is also that person's employee seat is still included. A position with no role
     * cannot be selected and is left out of the bundle.
     *
     * @param principal grantor
     * @param request selected position and delegates
     * @return created rows
     */
    @Transactional
    public List<DelegationView> assign(RstPrincipal principal, AssignDelegationRequest request) {
        requireAssigner(principal);
        String selected = request.positionId().trim();
        List<String> positions = assignablePositionsForSelection(principal, selected);
        if (positions.isEmpty()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "delegation-position-out-of-scope",
                    "You can only assign a position in your delegation scope.");
        }
        if (workforce.roleTypesOfPosition(selected).isEmpty()) {
            throw positionWithoutRole();
        }
        return coverPositions(
                principal,
                withRoles(positions),
                request.delegateCcgids(),
                request.validFrom(),
                request.validUntil(),
                null);
    }

    /**
     * Positions the caller occupies and may delegate, with their open coverage.
     *
     * @param principal caller
     * @return rows
     */
    @Transactional
    public List<PositionAssignmentView> seats(RstPrincipal principal) {
        requireSignedIn(principal);
        return positionViews(withRoles(ownPositionIds(principal)), !loginIsAgentOnly(principal));
    }

    /**
     * Positions this person occupies. Every product role uses the same occupied seats.
     *
     * @param principal caller
     * @return position ids, empty when this login has no employee or held seat
     */
    private List<String> ownPositionIds(RstPrincipal principal) {
        Set<String> roles = principal.roles() == null ? Set.of() : principal.roles();
        return LoginPositions.of(workforce, principal.realCcgid(), roles);
    }

    private List<DelegationView> coverPositions(
            RstPrincipal principal,
            List<String> positionIds,
            List<String> delegateCcgids,
            Instant validFrom,
            Instant validUntil,
            Set<String> allowedDelegates) {
        List<DelegationView> created = new ArrayList<>();
        for (String positionId : positionIds) {
            created.addAll(coverPosition(
                    principal, positionId, delegateCcgids, validFrom, validUntil, allowedDelegates));
        }
        if (created.isEmpty()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "delegation-already-open",
                    "An open assignment to this person already exists for the position.");
        }
        return created;
    }

    private List<String> assignablePositionsForSelection(RstPrincipal principal, String selectedPositionId) {
        List<String> allowed = assignablePositionIds(principal);
        if (!allowed.contains(selectedPositionId)) {
            return List.of();
        }
        var occupant = workforce.occupant(selectedPositionId);
        if (occupant == null
                || occupant.ccgid() == null
                || occupant.ccgid().isBlank()
                || occupant.ccgid().equalsIgnoreCase(selectedPositionId)) {
            return List.of(selectedPositionId);
        }
        Set<String> held = new LinkedHashSet<>(workforce.heldPositionIds(occupant.ccgid()));
        return allowed.stream().filter(held::contains).toList();
    }

    /**
     * Positions this grantor may assign. A person who holds more than one of these
     * roles receives the union.
     *
     * @param principal grantor
     * @return position ids
     */
    private List<String> assignablePositionIds(RstPrincipal principal) {
        Set<String> roles = principal.roles() == null ? Set.of() : principal.roles();
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        String ccgid = principal.realCcgid();
        if (roles.contains("SUPERVISOR")) {
            ids.addAll(workforce.descendantPositionIds(ccgid, null));
        }
        if (roles.contains("SR_MANAGER")) {
            ids.addAll(workforce.descendantPositionIds(ccgid, Set.of("SUPERVISOR", "AGENT")));
        }
        if (roles.contains(RstRoles.DOMAIN_HEAD) || roles.contains(RstRoles.LOCAL_TRANSFORMATION_HEAD)) {
            ids.addAll(workforce.positionIdsInCenter(requireCenter(principal)));
        }
        return List.copyOf(ids);
    }

    /**
     * MyHR keeps positions whose role could not be derived. A delegate receives the
     * position's roles, so such a position has nothing to delegate.
     */
    private List<String> withRoles(List<String> positionIds) {
        if (positionIds.isEmpty()) {
            return List.of();
        }
        var roles = workforce.roleTypesByPosition(positionIds);
        return positionIds.stream()
                .filter(positionId -> !roles.getOrDefault(positionId, List.of()).isEmpty())
                .toList();
    }

    private static ApiException positionWithoutRole() {
        return new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "delegation-position-without-role",
                "This position has no role to delegate.");
    }

    private List<DelegationView> coverPosition(
            RstPrincipal principal,
            String positionId,
            List<String> delegateCcgids,
            Instant validFrom,
            Instant validUntil,
            Set<String> allowedDelegates) {
        Instant now = clock.instant();
        requireOpenRange(validFrom, validUntil, now);
        if (hasOpenReceived(principal.realCcgid(), now)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "delegation-chain-forbidden",
                    "You cannot delegate a position while you are a delegate for someone else.");
        }
        String center = requireCenter(principal);
        List<String> roles = workforce.roleTypesOfPosition(positionId);
        if (roles.isEmpty()) {
            throw positionWithoutRole();
        }
        var occupant = workforce.occupant(positionId);
        String occupantCcgid = occupant != null && occupant.ccgid() != null && !occupant.ccgid().isBlank()
                ? occupant.ccgid()
                : positionId;
        String occupantName = occupant != null && occupant.name() != null && !occupant.name().isBlank()
                ? occupant.name()
                : positionId;
        Set<String> delegates = new LinkedHashSet<>();
        for (String raw : delegateCcgids) {
            if (raw != null && !raw.isBlank()) {
                delegates.add(raw.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (delegates.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "delegate-not-found",
                    "Select at least one person.");
        }
        List<DelegationView> created = new ArrayList<>();
        for (String delegateCcgid : delegates) {
            if (delegateCcgid.equalsIgnoreCase(occupantCcgid)) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "cannot-delegate-self",
                        "The current occupant cannot cover their own position.");
            }
            OrgPerson delegate = workforce.findActivePerson(delegateCcgid)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.UNPROCESSABLE_ENTITY,
                            "delegate-not-found",
                            SourceCopy.personNotInSnapshot()));
            if (!workforce.personInCenter(delegateCcgid, center)) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "delegate-center-mismatch",
                        "You can only assign someone in your Center.");
            }
            if (allowedDelegates != null && !allowedDelegates.contains(delegateCcgid)) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "delegate-out-of-scope",
                        "You can only assign someone in your delegation scope.");
            }
            if (!delegations.findOpenPositionDelegate(positionId, delegateCcgid, OPEN).isEmpty()) {
                continue;
            }
            if (hasOpenGranted(delegateCcgid, now)) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "delegation-chain-forbidden",
                        "This person has already granted their access to someone else.");
            }
            Delegation row = Delegation.assignPosition(
                    positionId,
                    Set.copyOf(roles),
                    occupantCcgid,
                    occupantName,
                    delegateCcgid,
                    delegate.getName(),
                    center,
                    principal.realCcgid(),
                    principal.displayName(),
                    validFrom,
                    validUntil,
                    now);
            row.refresh(now);
            audit(row, AuditAction.CREATE);
            created.add(DelegationView.from(delegations.save(row)));
        }
        return created;
    }

    /**
     * Positions this grantor may assign, with their open coverage. A position with no
     * role is listed only while it has open coverage, so that coverage can be revoked.
     *
     * @param principal grantor
     * @return rows
     */
    @Transactional
    public List<PositionAssignmentView> assignments(RstPrincipal principal) {
        requireGrantor(principal);
        return positionViews(assignablePositionIds(principal), false).stream()
                .filter(row -> !row.roles().isEmpty() || !row.delegations().isEmpty())
                .toList();
    }

    /**
     * A login that already has LTH, Governance, Admin, or a management seat is not Agent.
     * Agent remains only when that is the person's only login role.
     */
    private static boolean loginIsAgentOnly(RstPrincipal principal) {
        Set<String> roles = principal.roles() == null ? Set.of() : principal.roles();
        if (roles.isEmpty()) {
            return true;
        }
        for (String role : roles) {
            if (role != null && !RstRoles.AGENT.equals(role)) {
                return false;
            }
        }
        return true;
    }

    private static List<String> withoutAgent(List<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return List.of();
        }
        return roles.stream().filter(role -> !RstRoles.AGENT.equals(role)).toList();
    }

    private List<PositionAssignmentView> positionViews(List<String> positionIds, boolean dropAgent) {
        if (positionIds.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        var coverage = refreshAll(delegations.findBySubjectPositionIdIn(positionIds), now);
        var occupants = workforce.occupants(positionIds);
        var roles = workforce.roleTypesByPosition(positionIds);
        List<PositionAssignmentView> rows = new ArrayList<>();
        for (String positionId : positionIds) {
            var occupant = occupants.get(positionId);
            List<DelegationView> open = coverage.stream()
                    .filter(row -> positionId.equals(row.getSubjectPositionId()) && row.getStatus().isOpen())
                    .map(DelegationView::from)
                    .toList();
            List<String> positionRoles = roles.getOrDefault(positionId, List.of());
            rows.add(new PositionAssignmentView(
                    positionId,
                    dropAgent ? withoutAgent(positionRoles) : positionRoles,
                    occupant == null ? null : occupant.name(),
                    occupant == null ? null : occupant.ccgid(),
                    open));
        }
        return rows;
    }

    /**
     * A revokes an open grant.
     *
     * @param principal real signed-in user
     * @param id delegation id
     * @return updated row
     */
    @Transactional
    public DelegationView revoke(RstPrincipal principal, UUID id) {
        requireGrantor(principal);
        Instant now = clock.instant();
        Delegation row = requireRevocable(principal, id, now);
        row.revoke(now);
        audit(row, AuditAction.REVOKE);
        return DelegationView.from(delegations.save(row));
    }

    private void audit(Delegation row, AuditAction action) {
        row.setLatestAuditEventId(audits.recordCurrent(
                        AuditObject.delegation(row), action, row.getSubjectPositionId(), describe(row, action))
                .getId());
    }

    private static AuditDetail describe(Delegation row, AuditAction action) {
        boolean ended = action == AuditAction.REVOKE;
        AuditDetail.Builder detail = AuditDetail.builder();
        grantField(detail, "Delegate", person(row.getDelegateName(), row.getDelegateCcgid()), ended);
        grantField(detail, "Acts for", person(row.getDelegatorName(), row.getDelegatorCcgid()), ended);
        grantField(detail, "Roles", AuditDetail.list(new TreeSet<>(row.roleSet())), ended);
        grantField(detail, "Valid from", localTime(row.getValidFrom(), row.getDelegatorCenter()), ended);
        grantField(detail, "Valid until", localTime(row.getValidUntil(), row.getDelegatorCenter()), ended);
        return detail.build();
    }

    private static void grantField(AuditDetail.Builder detail, String field, String value, boolean ended) {
        detail.change(field, ended ? value : null, ended ? null : value);
    }

    private static String person(String name, String ccgid) {
        return name == null || name.isBlank() || name.equalsIgnoreCase(ccgid) ? ccgid : name + " (" + ccgid + ")";
    }

    private static String localTime(Instant value, String center) {
        if (value == null) {
            return null;
        }
        return CenterZones.isKnown(center)
                ? AUDIT_TIME.format(value.atZone(CenterZones.of(center)))
                : value.toString();
    }

    /**
     * Grants issued by the real user.
     *
     * @param principal caller
     * @return rows
     */
    @Transactional
    public List<DelegationView> granted(RstPrincipal principal) {
        requireSignedIn(principal);
        Instant now = clock.instant();
        return refreshAll(delegations.findGrantedBy(principal.realCcgid()), now).stream()
                .map(DelegationView::from)
                .toList();
    }

    /**
     * Grants received by the real user.
     *
     * @param principal caller
     * @return rows
     */
    @Transactional
    public List<DelegationView> received(RstPrincipal principal) {
        requireSignedIn(principal);
        Instant now = clock.instant();
        return refreshAll(delegations.findReceivedBy(principal.realCcgid()), now).stream()
                .map(DelegationView::from)
                .toList();
    }

    /**
     * People the grantor may pick. Grant access and Assign delegates both list
     * everyone in the grantor's Center. Assignable positions stay on the
     * assignments list: subordinates for Supervisor and Sr Manager, every
     * position in the Center for Domain Head and LTH.
     *
     * @param principal grantor
     * @param q name / email / CCGID
     * @param scope {@code assignment} or blank
     * @param page 1-based page
     * @param pageSize page size
     * @return candidates
     */
    @Transactional(readOnly = true)
    public PageResponse<DelegationCandidateView> candidates(
            RstPrincipal principal, String q, String scope, int page, int pageSize) {
        requireGrantor(principal);
        String center = requireCenter(principal);
        return candidatePage(center, workforce.peopleInCenter(center, q, page, pageSize));
    }

    /**
     * Loads a usable delegation for the signed-in delegate and refreshes status.
     *
     * @param id delegation id
     * @param delegateCcgid real signed-in B
     * @return active row
     */
    @Transactional
    public Delegation requireUsable(UUID id, String delegateCcgid) {
        Instant now = clock.instant();
        Delegation row = delegations.findById(id)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN,
                        "delegation-inactive",
                        "Delegation ended. You are back to your own account."));
        if (row.refresh(now)) {
            delegations.save(row);
        }
        if (!row.getDelegateCcgid().equalsIgnoreCase(delegateCcgid) || !row.isUsable(now)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "delegation-inactive",
                    "Delegation ended. You are back to your own account.");
        }
        return row;
    }

    private static PageResponse<DelegationCandidateView> candidatePage(
            String center, PageResponse<TimesheetReadService.CenterPerson> source) {
        List<DelegationCandidateView> items = source.items().stream()
                .map(person -> new DelegationCandidateView(
                        person.ccgid(), person.name(), center, person.email()))
                .toList();
        return new PageResponse<>(items, source.page(), source.pageSize(), source.total(), source.totalPages());
    }

    private String requireCenter(RstPrincipal principal) {
        String center = principal.center();
        if (center != null && !center.isBlank()) {
            return center.trim();
        }
        return workforce.findActiveCenter(principal.realCcgid())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.CONFLICT,
                        "identity-center-missing",
                        "Current identity has no Center."));
    }

    private boolean hasOpenReceived(String ccgid, Instant now) {
        return hasOpen(delegations.findReceivedBy(ccgid), now);
    }

    private boolean hasOpenGranted(String ccgid, Instant now) {
        return hasOpen(delegations.findGrantedBy(ccgid), now);
    }

    private boolean hasOpen(List<Delegation> rows, Instant now) {
        return refreshAll(rows, now).stream().anyMatch(row -> row.getStatus().isOpen());
    }

    private List<Delegation> refreshAll(List<Delegation> rows, Instant now) {
        for (Delegation row : rows) {
            if (row.refresh(now)) {
                delegations.save(row);
            }
        }
        return rows;
    }

    private Delegation requireRevocable(RstPrincipal principal, UUID id, Instant now) {
        Delegation row = delegations.findById(id)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "delegation-not-found", "The delegation was not found."));
        if (row.refresh(now)) {
            delegations.save(row);
        }
        String ccgid = principal.realCcgid();
        boolean owner = row.getDelegatorCcgid().equalsIgnoreCase(ccgid)
                || (row.getAssignedByCcgid() != null && row.getAssignedByCcgid().equalsIgnoreCase(ccgid));
        boolean inScope = row.getSubjectPositionId() != null
                && assignablePositionIds(principal).contains(row.getSubjectPositionId());
        if (!owner && !inScope) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "delegation-not-owner",
                    "You cannot revoke this delegation.");
        }
        if (!row.getStatus().isOpen()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "delegation-not-open",
                    "This delegation has already ended.");
        }
        return row;
    }

    private static void requireOpenRange(Instant validFrom, Instant validUntil, Instant now) {
        if (validFrom != null && validUntil != null && !validUntil.isAfter(validFrom)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-delegation-range",
                    "validUntil must be after validFrom.");
        }
        if (validUntil != null && !validUntil.isAfter(now)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-delegation-range",
                    "validUntil must be in the future.");
        }
    }

    private static void requireGrantor(RstPrincipal principal) {
        requireRealUser(principal);
        if (!principal.canGrantDelegation()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "delegation-grant-forbidden",
                    "This role cannot grant a delegation.");
        }
    }

    private static void requireAssigner(RstPrincipal principal) {
        requireRealUser(principal);
        if (!principal.canAssignDelegation()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "delegation-assign-forbidden",
                    "This role cannot assign a position.");
        }
    }

    private static void requireRealUser(RstPrincipal principal) {
        requireSignedIn(principal);
        if (principal.isDelegated()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "delegation-write-forbidden",
                    "Delegation cannot be managed while acting as another user.");
        }
    }

    private static void requireSignedIn(RstPrincipal principal) {
        if (principal == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED, "unauthenticated", "Authentication is required.");
        }
    }
}
