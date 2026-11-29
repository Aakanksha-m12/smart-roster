package in.datastraw.roster.service;

import in.datastraw.roster.domain.Assignment;
import in.datastraw.roster.domain.AvailabilityBlock;
import in.datastraw.roster.domain.BrandProcess;
import in.datastraw.roster.domain.CoverageOverride;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.LeaveRequest;
import in.datastraw.roster.domain.OperatingCalendar;
import in.datastraw.roster.domain.PublicHoliday;
import in.datastraw.roster.domain.WeeklyOffPolicy;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.repository.AssignmentRepository;
import in.datastraw.roster.repository.AvailabilityBlockRepository;
import in.datastraw.roster.repository.BrandProcessRepository;
import in.datastraw.roster.repository.CoverageOverrideRepository;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.LeaveRequestRepository;
import in.datastraw.roster.repository.OperatingCalendarRepository;
import in.datastraw.roster.repository.PublicHolidayRepository;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Database to engine input. No scheduling logic lives here.
 *
 * Two rules are enforced at this boundary because they are data rules, not algorithm
 * rules:
 *
 *   1. Only ACTIVE employees with at least one assignment overlapping the month are
 *      rostered. Bench staff and unallocated pod leads are capacity, not cover; putting
 *      them in the plan would make every idle day look like a weekly off.
 *   2. Only APPROVED leave blocks a day. PENDING leave is visible to managers but must
 *      not reduce capacity.
 *
 * The assembler is read-only, so it can be called from a report without opening a
 * write transaction.
 */
@Service
public class EngineInputAssembler {

    private final EmployeeRepository employees;
    private final BrandProcessRepository brandProcesses;
    private final OperatingCalendarRepository calendars;
    private final AssignmentRepository assignments;
    private final WeeklyOffPolicyRepository policies;
    private final LeaveRequestRepository leaves;
    private final PublicHolidayRepository holidays;
    private final CoverageOverrideRepository overrides;
    private final AvailabilityBlockRepository blocks;

    public EngineInputAssembler(EmployeeRepository employees,
            BrandProcessRepository brandProcesses,
            OperatingCalendarRepository calendars,
            AssignmentRepository assignments,
            WeeklyOffPolicyRepository policies,
            LeaveRequestRepository leaves,
            PublicHolidayRepository holidays,
            CoverageOverrideRepository overrides,
            AvailabilityBlockRepository blocks) {
        this.employees = employees;
        this.brandProcesses = brandProcesses;
        this.calendars = calendars;
        this.assignments = assignments;
        this.policies = policies;
        this.leaves = leaves;
        this.holidays = holidays;
        this.overrides = overrides;
        this.blocks = blocks;
    }

    @Transactional(readOnly = true)
    public EngineInput assemble(YearMonth month, long seed) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();

        List<BrandProcess> bps = brandProcesses.findAllByOrderByIdAsc();
        Map<Long, OperatingCalendar> calendarById = new HashMap<>();
        for (OperatingCalendar calendar : calendars.findAllByOrderByIdAsc()) {
            calendarById.put(calendar.getId(), calendar);
        }

        List<Assignment> monthAssignments = assignments.findOverlapping(first, last);
        Set<Long> assignedEmployeeIds = new HashSet<>();
        for (Assignment assignment : monthAssignments) {
            assignedEmployeeIds.add(assignment.getEmployeeId());
        }

        List<Employee> rostered = new ArrayList<>();
        for (Employee employee : employees.findByStatusOrderByIdAsc("ACTIVE")) {
            if (assignedEmployeeIds.contains(employee.getId())) {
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
                    bp.getPriority()));
        }

        List<EngineInput.EmployeeDef> employeeDefs = new ArrayList<>();
        for (Employee employee : rostered) {
            WeeklyOffPolicy policy = policyByEmployee.get(employee.getId());
            employeeDefs.add(new EngineInput.EmployeeDef(
                    employee.getId(),
                    employee.getFullName(),
                    employee.getPodId(),
                    policy == null
                            ? EngineInput.WeeklyOffRule.ROLLING_7
                            : EngineInput.WeeklyOffRule.valueOf(policy.getRule()),
                    policy == null ? 1 : policy.getOffsPerWeek(),
                    policy == null ? Set.of(DayOfWeek.SUNDAY) : parseDays(policy.getPreferredDays()),
                    policy == null || Boolean.TRUE.equals(policy.getFlexible())));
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
                    block.getEmployeeId(), block.getFromDate(), block.getToDate()));
        }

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
                seed);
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
