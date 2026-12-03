package in.datastraw.roster.service;

import in.datastraw.roster.domain.Assignment;
import in.datastraw.roster.domain.AvailabilityBlock;
import in.datastraw.roster.domain.Brand;
import in.datastraw.roster.domain.BrandProcess;
import in.datastraw.roster.domain.BusinessProcess;
import in.datastraw.roster.domain.CoverageOverride;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.LeaveRequest;
import in.datastraw.roster.domain.OperatingCalendar;
import in.datastraw.roster.domain.PublicHoliday;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.domain.WeeklyOffPolicy;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.OffCaps;
import in.datastraw.roster.engine.RestRules;
import in.datastraw.roster.repository.AssignmentRepository;
import in.datastraw.roster.repository.AvailabilityBlockRepository;
import in.datastraw.roster.repository.BrandProcessRepository;
import in.datastraw.roster.repository.BrandRepository;
import in.datastraw.roster.repository.BusinessProcessRepository;
import in.datastraw.roster.repository.CoverageOverrideRepository;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.LeaveRequestRepository;
import in.datastraw.roster.repository.OperatingCalendarRepository;
import in.datastraw.roster.repository.PublicHolidayRepository;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.repository.WeeklyOffPolicyRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Database to engine input. No scheduling logic lives here.
 *
 * Three rules are enforced at this boundary because they are data rules, not algorithm
 * rules:
 *
 *   1. Only ACTIVE employees are always rostered, even when they have no assignment
 *      this month: the admin must be able to see every person and why they are idle.
 *      BENCH staff join only when they hold an assignment overlapping the month.
 *   2. Only brand-processes with {@code active = true} exist for the engine. A brand
 *      that does not buy a process creates no demand and its assignments are ignored.
 *   3. Only APPROVED leave blocks a day. PENDING leave is visible to managers but must
 *      not reduce capacity.
 *
 * The assembler is read-only, so it can be called from a report without opening a
 * write transaction.
 */
@Service
public class EngineInputAssembler {

    private final EmployeeRepository employees;
    private final BrandProcessRepository brandProcesses;
    private final BrandRepository brands;
    private final BusinessProcessRepository processes;
    private final OperatingCalendarRepository calendars;
    private final AssignmentRepository assignments;
    private final WeeklyOffPolicyRepository policies;
    private final LeaveRequestRepository leaves;
    private final PublicHolidayRepository holidays;
    private final CoverageOverrideRepository overrides;
    private final AvailabilityBlockRepository blocks;
    private final RosterRepository rosters;
    private final RosterDayRepository rosterDays;
    private final JdbcTemplate jdbc;
    private final double companyOffShare;
    private final double podOffShare;
    private final double weekendOffShare;

    public EngineInputAssembler(EmployeeRepository employees,
            BrandProcessRepository brandProcesses,
            BrandRepository brands,
            BusinessProcessRepository processes,
            OperatingCalendarRepository calendars,
            AssignmentRepository assignments,
            WeeklyOffPolicyRepository policies,
            LeaveRequestRepository leaves,
            PublicHolidayRepository holidays,
            CoverageOverrideRepository overrides,
            AvailabilityBlockRepository blocks,
            RosterRepository rosters,
            RosterDayRepository rosterDays,
            JdbcTemplate jdbc,
            @Value("${roster.off-caps.company-share:0.30}") double companyOffShare,
            @Value("${roster.off-caps.pod-share:0.35}") double podOffShare,
            @Value("${roster.off-caps.weekend-share:0.20}") double weekendOffShare) {
        this.employees = employees;
        this.brandProcesses = brandProcesses;
        this.brands = brands;
        this.processes = processes;
        this.calendars = calendars;
        this.assignments = assignments;
        this.policies = policies;
        this.leaves = leaves;
        this.holidays = holidays;
        this.overrides = overrides;
        this.blocks = blocks;
        this.rosters = rosters;
        this.rosterDays = rosterDays;
        this.jdbc = jdbc;
        this.companyOffShare = companyOffShare;
        this.podOffShare = podOffShare;
        this.weekendOffShare = weekendOffShare;
    }

    @Transactional(readOnly = true)
    public EngineInput assemble(YearMonth month, long seed) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();

        /*
         * Only an active brand-process creates demand. A brand that does not buy a
         * process is marked inactive in master data, so its ACC/NDR row stops appearing
         * in coverage instead of looking like a permanent gap.
         */
        List<BrandProcess> bps = brandProcesses.findAllByOrderByIdAsc().stream()
                .filter(bp -> Boolean.TRUE.equals(bp.getActive()))
                .toList();
        Set<Long> activeBrandProcessIds = new HashSet<>();
        for (BrandProcess bp : bps) {
            activeBrandProcessIds.add(bp.getId());
        }
        Map<Long, String> brandNameById = new HashMap<>();
        for (Brand brand : brands.findAllByOrderByIdAsc()) {
            brandNameById.put(brand.getId(), brand.getName());
        }
        Map<Long, String> processNameById = new HashMap<>();
        for (BusinessProcess process : processes.findAllByOrderByIdAsc()) {
            processNameById.put(process.getId(), process.getName());
        }

        Map<Long, OperatingCalendar> calendarById = new HashMap<>();
        for (OperatingCalendar calendar : calendars.findAllByOrderByIdAsc()) {
            calendarById.put(calendar.getId(), calendar);
        }

        List<Assignment> monthAssignments = assignments.findOverlapping(first, last).stream()
                .filter(a -> activeBrandProcessIds.contains(a.getBrandProcessId()))
                .toList();
        Set<Long> assignedEmployeeIds = new HashSet<>();
        for (Assignment assignment : monthAssignments) {
            assignedEmployeeIds.add(assignment.getEmployeeId());
        }

        /*
         * Relief is real capacity. Active and bench staff who are not assigned this
         * month still join the input when they hold at least one eligibility link, so a
         * trained Flex person can cover a gap without a master-data assignment.
         */
        List<EngineInput.EligibilityDef> eligibilityDefs = new ArrayList<>();
        Set<Long> eligibleEmployeeIds = new HashSet<>();
        jdbc.query("""
                select employee_id, process_id, level
                from employee_eligibility
                order by employee_id, process_id
                """, rs -> {
                    long employeeId = rs.getLong("employee_id");
                    eligibilityDefs.add(new EngineInput.EligibilityDef(
                            employeeId, rs.getLong("process_id"), rs.getString("level")));
                    eligibleEmployeeIds.add(employeeId);
                });

        /*
         * Every ACTIVE employee appears in the company roster, even with no assignment,
         * so an operations manager can see the whole team in one place. BENCH staff join
         * only when they hold an assignment this month (for example the December bench
         * cover); an unassigned bench person is not part of the team plan.
         */
        List<Employee> rostered = new ArrayList<>();
        Set<Long> included = new HashSet<>();
        for (Employee employee : employees.findByStatusOrderByIdAsc("ACTIVE")) {
            if (included.add(employee.getId())) {
                rostered.add(employee);
            }
        }
        for (Employee employee : employees.findByStatusOrderByIdAsc("BENCH")) {
            if (assignedEmployeeIds.contains(employee.getId())
                    && included.add(employee.getId())) {
                rostered.add(employee);
            }
        }

        Map<Long, WeeklyOffPolicy> policyByEmployee = new HashMap<>();
        for (WeeklyOffPolicy policy : policies.findAll()) {
            policyByEmployee.put(policy.getEmployeeId(), policy);
        }

        List<EngineInput.BrandProcessDef> brandProcessDefs = new ArrayList<>();
        for (BrandProcess bp : bps) {
            OperatingCalendar calendar = calendarById.get(bp.getOperatingCalendarId());
            if (calendar == null) {
                throw new IllegalStateException(
                        "brand_process " + bp.getId() + " points at missing calendar "
                                + bp.getOperatingCalendarId());
            }
            brandProcessDefs.add(new EngineInput.BrandProcessDef(
                    bp.getId(),
                    bp.getBrandId(),
                    bp.getProcessId(),
                    calendar.getWeekdayMask(),
                    Boolean.TRUE.equals(calendar.getWorksOnPublicHoliday()),
                    bp.getMinHeadcount(),
                    bp.getPriority(),
                    brandNameById.get(bp.getBrandId()),
                    processNameById.get(bp.getProcessId())));
        }

        List<EngineInput.EmployeeDef> employeeDefs = new ArrayList<>();
        for (Employee employee : rostered) {
            WeeklyOffPolicy policy = policyByEmployee.get(employee.getId());
            EngineInput.OffPreference preference = policy == null
                    ? EngineInput.OffPreference.FLEXIBLE
                    : EngineInput.OffPreference.valueOf(policy.getPolicy());
            /*
             * FLEXIBLE means "I do not mind which weekday". Keeping the stored preferred
             * days on a FLEXIBLE employee made the placer and the UI behave as if Sunday
             * were a real preference, which is the phantom bias the review found.
             */
            Set<DayOfWeek> preferred = preference == EngineInput.OffPreference.FLEXIBLE
                    ? Set.of()
                    : policy == null ? Set.of(DayOfWeek.SUNDAY) : parseDays(policy.getPreferredDays());
            employeeDefs.add(new EngineInput.EmployeeDef(
                    employee.getId(),
                    employee.getFullName(),
                    employee.getPodId(),
                    policy == null
                            ? EngineInput.WeeklyOffRule.ROLLING_7
                            : EngineInput.WeeklyOffRule.valueOf(policy.getRule()),
                    policy == null ? 1 : policy.getOffsPerWeek(),
                    preferred,
                    preference));
        }

        List<EngineInput.AssignmentDef> assignmentDefs = new ArrayList<>();
        for (Assignment assignment : monthAssignments) {
            if (!assignedEmployeeIds.contains(assignment.getEmployeeId())) {
                continue;
            }
            assignmentDefs.add(new EngineInput.AssignmentDef(
                    assignment.getEmployeeId(),
                    assignment.getBrandProcessId(),
                    assignment.getAllocationPct(),
                    Boolean.TRUE.equals(assignment.getPrimary()),
                    assignment.getEffectiveFrom(),
                    assignment.getEffectiveTo()));
        }

        List<EngineInput.LeaveDef> leaveDefs = new ArrayList<>();
        for (LeaveRequest leave : leaves
                .findByStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual("APPROVED", last, first)) {
            leaveDefs.add(new EngineInput.LeaveDef(
                    leave.getEmployeeId(), leave.getFromDate(), leave.getToDate()));
        }

        List<EngineInput.HolidayDef> holidayDefs = new ArrayList<>();
        for (PublicHoliday holiday : holidays.findByDayBetweenOrderByDayAsc(first, last)) {
            holidayDefs.add(new EngineInput.HolidayDef(holiday.getDay(), holiday.getBrandId()));
        }

        List<EngineInput.OverrideDef> overrideDefs = new ArrayList<>();
        for (CoverageOverride override : overrides.findByDayBetweenOrderByDayAsc(first, last)) {
            overrideDefs.add(new EngineInput.OverrideDef(
                    override.getBrandProcessId(), override.getDay(), override.getRequiredHeadcount()));
        }

        List<EngineInput.BlockDef> blockDefs = new ArrayList<>();
        for (AvailabilityBlock block : blocks.findOverlapping(first, last)) {
            blockDefs.add(new EngineInput.BlockDef(
                    block.getEmployeeId(), block.getFromDate(), block.getToDate(), "Availability block"));
        }
        // An availed comp-off day is a day the person already took. Loading it as a
        // block is what stops a regeneration from rostering them back to work.
        jdbc.query("""
                select employee_id, availed_on
                from comp_off_ledger
                where status = 'AVAILED' and availed_on between ? and ?
                """, rs -> {
                    blockDefs.add(new EngineInput.BlockDef(
                            rs.getLong("employee_id"),
                            rs.getObject("availed_on", LocalDate.class),
                            rs.getObject("availed_on", LocalDate.class),
                            "Comp-off already availed"));
                }, first, last);

        return new EngineInput(
                month,
                brandProcessDefs,
                employeeDefs,
                assignmentDefs,
                leaveDefs,
                holidayDefs,
                overrideDefs,
                blockDefs,
                EngineInput.ScoringWeights.defaults(),
                seed,
                trailingRuns(month),
                new OffCaps(companyOffShare, podOffShare, weekendOffShare),
                boundaryCredits(month),
                eligibilityDefs);
    }

    /**
     * The run of working days each employee carried in from the previous month.
     *
     * A published previous month is the plan people actually followed, so it wins over a
     * newer draft; the latest draft is used only as a fallback. Only WORKING days
     * continue a run - a weekly off, holiday, leave day or closed calendar breaks it -
     * and the walk stops at the first such day or six days, whichever comes first.
     */
    private Map<Long, Integer> trailingRuns(YearMonth month) {
        Roster latest = previousRoster(month);
        if (latest == null) {
            return Map.of();
        }
        Map<Long, Map<LocalDate, String>> statusByEmployee = statusByEmployee(latest);

        LocalDate monthEnd = month.minusMonths(1).atEndOfMonth();
        Map<Long, Integer> runs = new HashMap<>();
        for (Map.Entry<Long, Map<LocalDate, String>> entry : statusByEmployee.entrySet()) {
            Map<LocalDate, String> statusByDay = entry.getValue();
            int run = 0;
            for (LocalDate day = monthEnd;
                    run < EngineInput.MAX_CONSECUTIVE_DAYS
                            && "WORKING".equals(statusByDay.get(day));
                    day = day.minusDays(1)) {
                run++;
            }
            if (run > 0) {
                runs.put(entry.getKey(), run);
            }
        }
        return Map.copyOf(runs);
    }

    /**
     * Weekly-off credits already earned in the part of the first ISO week that fell in
     * the previous month. Without this a month that starts on a Tuesday would ask for a
     * second rest day in a week that already had one.
     *
     * A WEEKLY_OFF and a regular CLOSED weekday both credit rest; a public holiday and
     * leave do not, which is why only those two statuses are counted.
     */
    private Map<Long, Integer> boundaryCredits(YearMonth month) {
        Roster previousRoster = previousRoster(month);
        if (previousRoster == null) {
            return Map.of();
        }
        String firstWeek = RestRules.isoWeekKey(month.atDay(1));
        Map<Long, Integer> credits = new HashMap<>();
        for (RosterDay day : rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(previousRoster.getId())) {
            if (!firstWeek.equals(RestRules.isoWeekKey(day.getDay()))) {
                continue;
            }
            if ("WEEKLY_OFF".equals(day.getStatus()) || "CLOSED".equals(day.getStatus())) {
                credits.merge(day.getEmployeeId(), 1, Integer::sum);
            }
        }
        return Map.copyOf(credits);
    }

    /**
     * The roster the new month should carry from: a published previous month if there is
     * one, else the latest draft. Returns null when the previous month has no roster.
     */
    private Roster previousRoster(YearMonth month) {
        List<Roster> previousRosters =
                rosters.findByRosterMonthOrderByVersionDesc(month.minusMonths(1).toString());
        if (previousRosters.isEmpty()) {
            return null;
        }
        return previousRosters.stream()
                .filter(r -> "PUBLISHED".equals(r.getStatus()))
                .findFirst()
                .orElse(previousRosters.get(0));
    }

    private Map<Long, Map<LocalDate, String>> statusByEmployee(Roster roster) {
        Map<Long, Map<LocalDate, String>> statusByEmployee = new HashMap<>();
        for (RosterDay day : rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(roster.getId())) {
            statusByEmployee.computeIfAbsent(day.getEmployeeId(), key -> new HashMap<>())
                    .put(day.getDay(), day.getStatus());
        }
        return statusByEmployee;
    }

    /** Employees who are active but have no assignment this month. */
    @Transactional(readOnly = true)
    public List<Employee> unallocated(YearMonth month) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        Set<Long> assigned = new HashSet<>();
        for (Assignment assignment : assignments.findOverlapping(first, last)) {
            assigned.add(assignment.getEmployeeId());
        }
        List<Employee> result = new ArrayList<>();
        for (Employee employee : employees.findByStatusOrderByIdAsc("ACTIVE")) {
            if (!assigned.contains(employee.getId())) {
                result.add(employee);
            }
        }
        return result;
    }

    private static Set<DayOfWeek> parseDays(String preferredDays) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        if (preferredDays == null || preferredDays.isBlank()) {
            return days;
        }
        for (String token : preferredDays.split(",")) {
            days.add(parseDay(token));
        }
        return days;
    }

    private static DayOfWeek parseDay(String token) {
        String value = token.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "MON", "MONDAY" -> DayOfWeek.MONDAY;
            case "TUE", "TUESDAY" -> DayOfWeek.TUESDAY;
            case "WED", "WEDNESDAY" -> DayOfWeek.WEDNESDAY;
            case "THU", "THURSDAY" -> DayOfWeek.THURSDAY;
            case "FRI", "FRIDAY" -> DayOfWeek.FRIDAY;
            case "SAT", "SATURDAY" -> DayOfWeek.SATURDAY;
            case "SUN", "SUNDAY" -> DayOfWeek.SUNDAY;
            default -> throw new IllegalStateException("Unknown preferred off day: " + token);
        };
    }
}
