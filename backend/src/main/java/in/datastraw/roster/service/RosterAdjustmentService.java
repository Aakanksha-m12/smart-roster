package in.datastraw.roster.service;

import in.datastraw.roster.domain.BrandProcess;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterCoverage;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.AvailabilityIndex;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.OffPolicy;
import in.datastraw.roster.engine.RestRules;
import in.datastraw.roster.repository.BrandProcessRepository;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.security.ScopeGuard;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffCredit;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffCreditRequest;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffRequest;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffSummary;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.OffSwapPreview;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.OffSwapRequest;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.OffSwapResult;
import in.datastraw.roster.web.dto.RosterDtos.CellEditResult;
import in.datastraw.roster.web.dto.RosterDtos.CellRow;
import in.datastraw.roster.web.dto.RosterDtos.ConflictDto;
import in.datastraw.roster.web.dto.RosterDtos.CoverageSummary;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Roster adjustments that span more than one cell.
 *
 * A weekly off is moved by swapping a rest day with a working day: the brand worked on
 * the working day moves to the old rest day, so the person keeps the same number of
 * working days and the same brand. Comp-off turns a working day into a day off and
 * consumes a ledger credit. Both re-check the hard rules (assignment, calendar, leave,
 * unavailability, six-day rest) and both recompute coverage.
 */
@Service
public class RosterAdjustmentService {

    private static final int MAX_CONSECUTIVE_WORKING_DAYS = RestRules.MAX_CONSECUTIVE_DAYS;
    private static final int DEFAULT_CREDIT_VALIDITY_DAYS = 90;

    private final RosterQueryService rosterQuery;
    private final ConflictService conflictService;
    private final RosterDayRepository rosterDays;
    private final EmployeeRepository employees;
    private final BrandProcessRepository brandProcesses;
    private final MasterDataLookup lookup;
    private final CurrentUserService currentUsers;
    private final ScopeGuard scopeGuard;
    private final EngineInputAssembler assembler;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final CoverageService coverageService;

    public RosterAdjustmentService(RosterQueryService rosterQuery, ConflictService conflictService,
            RosterDayRepository rosterDays, EmployeeRepository employees,
            BrandProcessRepository brandProcesses, MasterDataLookup lookup,
            CurrentUserService currentUsers, ScopeGuard scopeGuard,
            EngineInputAssembler assembler, JdbcTemplate jdbc, AuditService audit,
            CoverageService coverageService) {
        this.rosterQuery = rosterQuery;
        this.conflictService = conflictService;
        this.rosterDays = rosterDays;
        this.employees = employees;
        this.brandProcesses = brandProcesses;
        this.lookup = lookup;
        this.currentUsers = currentUsers;
        this.scopeGuard = scopeGuard;
        this.assembler = assembler;
        this.jdbc = jdbc;
        this.audit = audit;
        this.coverageService = coverageService;
    }

    // ------------------------------------------------------------ off swap

    @Transactional(readOnly = true)
    public OffSwapPreview previewOffSwap(YearMonth month, Integer version, OffSwapRequest request) {
        Check check = checkOffSwap(month, version, request);
        return new OffSwapPreview(check.feasible(), check.reason(), check.brandProcessId(),
                check.brandProcessLabel(), check.warnings());
    }

    @Transactional
    public OffSwapResult offSwap(YearMonth month, Integer version, OffSwapRequest request) {
        CurrentUser user = currentUsers.require();
        Check check = checkOffSwap(month, version, request);
        if (!check.feasible()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, check.reason());
        }
        Roster roster = check.roster();
        Employee employee = check.employee();
        int expectedRowVersion = request.rowVersion() == null
                ? roster.getRowVersion() : request.rowVersion();

        int locked = jdbc.update("""
                update roster set row_version = row_version + 1
                where id = ? and row_version = ?
                """, roster.getId(), expectedRowVersion);
        if (locked == 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "The roster changed since it was loaded; refresh and try again");
        }

        // fromDay becomes the working day; toDay becomes the rest day.
        jdbc.update("""
                update roster_day
                set status = 'WORKING', brand_id = ?, brand_process_id = ?,
                    is_manual = true, note = ?
                where roster_id = ? and employee_id = ? and day = ?
                """, check.brandId(), check.brandProcessId(), blankToNull(request.note()),
                roster.getId(), employee.getId(), request.fromDay());
        jdbc.update("""
                update roster_day
                set status = 'WEEKLY_OFF', brand_id = null, brand_process_id = null,
                    is_manual = true, note = ?
                where roster_id = ? and employee_id = ? and day = ?
                """, blankToNull(request.note()), roster.getId(), employee.getId(),
                request.toDay());

        coverageService.recomputeDay(roster.getId(), request.fromDay(),
                Set.of(check.brandId()));
        coverageService.recomputeDay(roster.getId(), request.toDay(),
                Set.of(check.brandId()));

        audit.record("ROSTER_OFF_SWAPPED", "roster", roster.getId(), Map.of(
                "employeeId", employee.getId(),
                "from", request.fromDay().toString(),
                "to", request.toDay().toString(),
                "brandProcessId", check.brandProcessId()));

        MasterDataLookup.Snapshot snapshot = lookup.load(user);
        List<RosterCoverage> visible = rosterQuery.visibleCoverage(roster.getId(), snapshot);
        CoverageSummary summary = rosterQuery.summarise(visible);
        List<ConflictDto> conflicts = relevantConflicts(month, roster.getVersion(),
                employee.getId(), request.fromDay(), request.toDay());

        return new OffSwapResult(
                List.of(
                        new CellRow(employee.getId(), request.fromDay(), "WORKING",
                                check.brandProcessId()),
                        new CellRow(employee.getId(), request.toDay(), "WEEKLY_OFF", null)),
                summary,
                expectedRowVersion + 1,
                conflicts);
    }

    private Check checkOffSwap(YearMonth month, Integer version, OffSwapRequest request) {
        CurrentUser user = currentUsers.require();
        Roster roster = rosterQuery.resolve(month, version);
        if (!"DRAFT".equals(roster.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Only draft rosters can be adjusted; published rosters are immutable");
        }
        Employee employee = requireEmployee(request.employeeId());
        scopeGuard.requireCanEdit(employee);
        if (!employee.isActive()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    employee.getFullName() + " is not an active employee");
        }
        requireInMonth(month, request.fromDay());
        requireInMonth(month, request.toDay());
        if (request.fromDay().equals(request.toDay())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Choose two different days for an off swap");
        }

        RosterDay from = rosterDays
                .findByRosterIdAndEmployeeIdAndDay(roster.getId(), employee.getId(), request.fromDay())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "This employee has no cell on " + request.fromDay()));
        RosterDay to = rosterDays
                .findByRosterIdAndEmployeeIdAndDay(roster.getId(), employee.getId(), request.toDay())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "This employee has no cell on " + request.toDay()));

        List<String> warnings = new ArrayList<>();
        if (!"WEEKLY_OFF".equals(from.getStatus())) {
            return Check.infeasible(roster, employee, request.fromDay() + " is "
                    + from.getStatus() + ", not a weekly off", warnings);
        }
        if (!"WORKING".equals(to.getStatus()) || to.getBrandProcessId() == null) {
            return Check.infeasible(roster, employee, request.toDay()
                    + " is not a working day, so there is no brand to move", warnings);
        }

        BrandProcess brandProcess = brandProcesses.findById(to.getBrandProcessId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "The brand-process on " + request.toDay() + " no longer exists"));
        MasterDataLookup.Snapshot snapshot = lookup.load(user);
        if (!snapshot.visibleBrandProcessIds().contains(brandProcess.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "That brand-process is outside your scope");
        }

        EngineInput input = assembler.assemble(month, roster.getSeed());
        DemandGrid grid = new DemandGrid(input);
        if (grid.required(brandProcess.getId(), request.fromDay()) == 0) {
            return Check.infeasible(roster, employee, brandProcessLabel(snapshot, brandProcess)
                    + " is closed on " + request.fromDay(), warnings);
        }
        boolean assigned = input.assignments().stream().anyMatch(a ->
                a.employeeId() == employee.getId()
                        && a.brandProcessId() == brandProcess.getId()
                        && a.activeOn(request.fromDay()));
        if (!assigned) {
            return Check.infeasible(roster, employee, employee.getFullName()
                    + " has no active assignment for "
                    + brandProcessLabel(snapshot, brandProcess) + " on " + request.fromDay(),
                    warnings);
        }
        boolean blocked = input.leaves().stream().anyMatch(l ->
                        l.employeeId() == employee.getId() && l.covers(request.fromDay()))
                || input.blocks().stream().anyMatch(b ->
                        b.employeeId() == employee.getId() && b.covers(request.fromDay()));
        if (blocked) {
            return Check.infeasible(roster, employee, employee.getFullName()
                    + " is on approved leave or unavailable on " + request.fromDay(), warnings);
        }

        int longestRun = longestWorkingRun(roster.getId(), employee.getId(), month,
                request.fromDay(), request.toDay(), input.carryFor(employee.getId()));
        if (longestRun > MAX_CONSECUTIVE_WORKING_DAYS) {
            return Check.infeasible(roster, employee, "That swap would leave "
                    + longestRun + " consecutive working days; the limit is "
                    + MAX_CONSECUTIVE_WORKING_DAYS, warnings);
        }

        // Before/after coverage for the process the working day moves on, so the preview
        // states the cost instead of only saying the swap is allowed.
        int coveredFrom = coverageOn(roster.getId(), brandProcess.getId(), request.fromDay());
        int coveredTo = coverageOn(roster.getId(), brandProcess.getId(), request.toDay());
        warnings.add("Coverage of " + brandProcessLabel(snapshot, brandProcess) + " on "
                + request.fromDay() + ": " + coveredFrom + " -> " + (coveredFrom + 1));
        warnings.add("Coverage of " + brandProcessLabel(snapshot, brandProcess) + " on "
                + request.toDay() + ": " + coveredTo + " -> " + Math.max(0, coveredTo - 1));
        if (coveredTo - 1 < grid.required(brandProcess.getId(), request.toDay())) {
            warnings.add("This swap drops " + brandProcessLabel(snapshot, brandProcess)
                    + " below its minimum headcount on " + request.toDay());
        }

        OffPolicy policy = new OffPolicy(input, grid);
        AvailabilityIndex availability = new AvailabilityIndex(input, grid.days());
        EngineInput.EmployeeDef employeeDef = input.employees().stream()
                .filter(e -> e.id() == employee.getId())
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        employee.getFullName() + " has no weekly-off policy for " + month));
        if (employeeDef.rule() == EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK) {
            Map<String, Integer> offsByWeek = new HashMap<>();
            for (RosterDay row : rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(roster.getId())) {
                if (Objects.equals(row.getEmployeeId(), employee.getId())
                        && "WEEKLY_OFF".equals(row.getStatus())
                        && !row.getDay().equals(request.fromDay())) {
                    offsByWeek.merge(RestRules.isoWeekKey(row.getDay()), 1, Integer::sum);
                }
            }
            offsByWeek.merge(RestRules.isoWeekKey(request.toDay()), 1, Integer::sum);
            for (OffPolicy.WeekRequirement week : policy.requirements(employeeDef, availability, offsByWeek)) {
                if (week.missing() > 0) {
                    return Check.infeasible(roster, employee, "That swap would leave ISO week "
                            + week.isoWeek() + " with " + week.credited()
                            + " rest day(s); the rule requires " + week.required(), warnings);
                }
            }
        }
        if (employeeDef.preference() == EngineInput.OffPreference.FIXED
                && !employeeDef.preferredOffDays().contains(request.toDay().getDayOfWeek())) {
            warnings.add(employeeDef.name() + " has a FIXED off preference for "
                    + employeeDef.preferredOffDays() + "; this moves it to "
                    + request.toDay().getDayOfWeek());
        }
        Integer offsOnToDay = jdbc.queryForObject("""
                select count(*) from roster_day
                where roster_id = ? and day = ? and status = 'WEEKLY_OFF'
                """, Integer.class, roster.getId(), request.toDay());
        int companyLimit = input.offCaps().companyLimit(input.employees().size());
        if (offsOnToDay != null && offsOnToDay + 1 > companyLimit) {
            warnings.add("This would put " + (offsOnToDay + 1)
                    + " people off on " + request.toDay() + "; the company cap is " + companyLimit);
        }

        if (to.getDay().isBefore(request.fromDay())) {
            warnings.add("The working day moves earlier in the month.");
        }
        return Check.feasible(roster, employee, brandProcess.getBrandId(),
                brandProcess.getId(), brandProcessLabel(snapshot, brandProcess), warnings);
    }

    /** Applies the proposed swap in memory and returns the longest run of working days. */
    private int longestWorkingRun(long rosterId, long employeeId, YearMonth month,
            LocalDate fromDay, LocalDate toDay, int carry) {
        boolean[] working = new boolean[month.lengthOfMonth()];
        for (RosterDay day : rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(rosterId)) {
            if (Objects.equals(day.getEmployeeId(), employeeId)
                    && "WORKING".equals(day.getStatus())
                    && YearMonth.from(day.getDay()).equals(month)) {
                working[day.getDay().getDayOfMonth() - 1] = true;
            }
        }
        // The previous month can already have put this employee on a run; a swap must not
        // turn that into a seventh consecutive working day.
        working[toDay.getDayOfMonth() - 1] = false;
        working[fromDay.getDayOfMonth() - 1] = true;
        return RestRules.longestRun(carry, working);
    }

    // ------------------------------------------------------------ comp-off

    @Transactional
    public CellEditResult takeCompOff(YearMonth month, Integer version, CompOffRequest request) {
        CurrentUser user = currentUsers.require();
        Roster roster = rosterQuery.resolve(month, version);
        if (!"DRAFT".equals(roster.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Only draft rosters can be adjusted; published rosters are immutable");
        }
        Employee employee = requireEmployee(request.employeeId());
        scopeGuard.requireCanEdit(employee);
        requireInMonth(month, request.day());

        RosterDay existing = rosterDays
                .findByRosterIdAndEmployeeIdAndDay(roster.getId(), employee.getId(), request.day())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "This employee has no cell on " + request.day()));
        if (!"WORKING".equals(existing.getStatus()) || existing.getBrandProcessId() == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Comp-off can only replace a working day");
        }

        Map<String, Object> credit = availableCredit(employee.getId(), request.day());
        if (credit == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    employee.getFullName() + " has no unexpired comp-off credit available");
        }
        long creditId = ((Number) credit.get("id")).longValue();

        int expectedRowVersion = request.rowVersion() == null
                ? roster.getRowVersion() : request.rowVersion();
        int locked = jdbc.update("""
                update roster set row_version = row_version + 1
                where id = ? and row_version = ?
                """, roster.getId(), expectedRowVersion);
        if (locked == 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "The roster changed since it was loaded; refresh and try again");
        }

        Long compOffBrandId = existing.getBrandId();
        jdbc.update("""
                update roster_day
                set status = 'COMP_OFF', brand_id = null, brand_process_id = null,
                    is_manual = true, is_relief = false, relief_reason = null, note = ?
                where roster_id = ? and employee_id = ? and day = ?
                """, blankToNull(request.note()), roster.getId(), employee.getId(), request.day());
        jdbc.update("""
                update comp_off_ledger
                set status = 'AVAILED', availed_on = ?
                where id = ? and status = 'EARNED'
                """, request.day(), creditId);

        if (compOffBrandId != null) {
            coverageService.recomputeDay(roster.getId(), request.day(), Set.of(compOffBrandId));
        }

        audit.record("ROSTER_COMP_OFF_TAKEN", "roster", roster.getId(), Map.of(
                "employeeId", employee.getId(),
                "day", request.day().toString(),
                "creditId", creditId));

        MasterDataLookup.Snapshot snapshot = lookup.load(user);
        List<RosterCoverage> visible = rosterQuery.visibleCoverage(roster.getId(), snapshot);
        CoverageSummary summary = rosterQuery.summarise(visible);
        List<ConflictDto> conflicts = relevantConflicts(month, roster.getVersion(),
                employee.getId(), request.day(), request.day());

        return new CellEditResult(
                new CellRow(employee.getId(), request.day(), "COMP_OFF", null),
                summary,
                expectedRowVersion + 1,
                conflicts);
    }

    @Transactional
    public CompOffCredit grantCredit(CompOffCreditRequest request) {
        Employee employee = requireEmployee(request.employeeId());
        LocalDate expiresOn = request.expiresOn() == null
                ? request.earnedOn().plusDays(DEFAULT_CREDIT_VALIDITY_DAYS)
                : request.expiresOn();
        if (expiresOn.isBefore(request.earnedOn())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The expiry date cannot be before the earned-on date");
        }
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    insert into comp_off_ledger
                        (employee_id, earned_on, status, expires_on, note)
                    values (?, ?, 'EARNED', ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, employee.getId());
            statement.setObject(2, request.earnedOn());
            statement.setObject(3, expiresOn);
            statement.setString(4, blankToNull(request.note()));
            return statement;
        }, keys);
        Number key = keys.getKey();
        if (key == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "The credit was saved but its id could not be read");
        }
        long id = key.longValue();
        audit.record("COMP_OFF_CREDITED", "comp_off_ledger", id, Map.of(
                "employeeId", employee.getId(),
                "earnedOn", request.earnedOn().toString(),
                "expiresOn", expiresOn.toString()));
        return new CompOffCredit(id, employee.getId(), employee.getFullName(),
                request.earnedOn(), "EARNED", null, expiresOn, blankToNull(request.note()));
    }

    @Transactional(readOnly = true)
    public List<CompOffCredit> credits() {
        CurrentUser user = currentUsers.require();
        Set<Long> visible = employees.findAllByOrderByIdAsc().stream()
                .filter(scopeGuard::canSeeEmployee)
                .map(Employee::getId)
                .collect(Collectors.toSet());
        if (visible.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                select c.id, c.employee_id, e.full_name, c.earned_on, c.status,
                       c.availed_on, c.expires_on, c.note
                from comp_off_ledger c
                join employee e on e.id = c.employee_id
                order by c.earned_on desc, c.id desc
                """, (rs, rowNum) -> new CompOffCredit(
                        rs.getLong("id"),
                        rs.getLong("employee_id"),
                        rs.getString("full_name"),
                        rs.getObject("earned_on", LocalDate.class),
                        rs.getString("status"),
                        rs.getObject("availed_on", LocalDate.class),
                        rs.getObject("expires_on", LocalDate.class),
                        rs.getString("note")))
                .stream()
                .filter(credit -> visible.contains(credit.employeeId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public CompOffSummary credits(long employeeId) {
        Employee employee = requireEmployee(employeeId);
        if (!scopeGuard.canSeeEmployee(employee)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "That employee is outside your scope");
        }
        List<CompOffCredit> credits = jdbc.query("""
                select c.id, c.employee_id, e.full_name, c.earned_on, c.status,
                       c.availed_on, c.expires_on, c.note
                from comp_off_ledger c
                join employee e on e.id = c.employee_id
                where c.employee_id = ?
                order by c.earned_on desc, c.id desc
                """, (rs, rowNum) -> new CompOffCredit(
                        rs.getLong("id"),
                        rs.getLong("employee_id"),
                        rs.getString("full_name"),
                        rs.getObject("earned_on", LocalDate.class),
                        rs.getString("status"),
                        rs.getObject("availed_on", LocalDate.class),
                        rs.getObject("expires_on", LocalDate.class),
                        rs.getString("note")), employeeId);
        int available = (int) credits.stream()
                .filter(credit -> "EARNED".equals(credit.status()))
                .filter(credit -> credit.expiresOn() == null
                        || !credit.expiresOn().isBefore(LocalDate.now()))
                .count();
        return new CompOffSummary(employeeId, available, credits);
    }

    private Map<String, Object> availableCredit(long employeeId, LocalDate day) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id from comp_off_ledger
                where employee_id = ? and status = 'EARNED'
                  and (expires_on is null or expires_on >= ?)
                order by earned_on asc, id asc
                limit 1
                """, employeeId, day);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // -------------------------------------------------------------- shared

    private Employee requireEmployee(Long employeeId) {
        return employees.findById(employeeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Employee " + employeeId + " does not exist"));
    }

    private static void requireInMonth(YearMonth month, LocalDate day) {
        if (!YearMonth.from(day).equals(month)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The day " + day + " is not in " + month);
        }
    }

    private int coverageOn(long rosterId, long brandProcessId, LocalDate day) {
        List<Integer> values = jdbc.queryForList("""
                select covered from roster_coverage
                where roster_id = ? and brand_process_id = ? and day = ?
                """, Integer.class, rosterId, brandProcessId, day);
        return values.isEmpty() ? 0 : values.get(0);
    }

    private List<ConflictDto> relevantConflicts(YearMonth month, int version, long employeeId,
            LocalDate first, LocalDate second) {
        Set<LocalDate> days = new LinkedHashSet<>(List.of(first, second));
        return conflictService.report(month, version).conflicts().stream()
                .filter(conflict -> Objects.equals(conflict.employeeId(), employeeId)
                        || (conflict.day() != null && days.contains(conflict.day())))
                .toList();
    }

    private static String brandProcessLabel(MasterDataLookup.Snapshot snapshot,
            BrandProcess brandProcess) {
        return snapshot.brandProcessLabel().getOrDefault(brandProcess.getId(),
                "Brand-process " + brandProcess.getId());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record Check(
            Roster roster,
            Employee employee,
            boolean feasible,
            String reason,
            Long brandId,
            Long brandProcessId,
            String brandProcessLabel,
            List<String> warnings) {

        static Check feasible(Roster roster, Employee employee, Long brandId, Long brandProcessId,
                String label, List<String> warnings) {
            return new Check(roster, employee, true, null, brandId, brandProcessId, label, warnings);
        }

        static Check infeasible(Roster roster, Employee employee, String reason,
                List<String> warnings) {
            return new Check(roster, employee, false, reason, null, null, null, warnings);
        }
    }
}
