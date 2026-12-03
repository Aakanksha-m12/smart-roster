package in.datastraw.roster.service;

import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.LeaveRequest;
import in.datastraw.roster.domain.Pod;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.LeaveRequestRepository;
import in.datastraw.roster.repository.PodRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.security.ScopeGuard;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.LeaveDtos.EmployeeLeaveImpact;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveCreateRequest;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveDecisionRequest;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveDecisionResult;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveImpact;
import in.datastraw.roster.web.dto.LeaveDtos.LeavePreview;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveRow;
import jakarta.persistence.EntityManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Leave is the clearest example of the "change handling" requirement: approving a
 * request changes capacity, so the API records the decision and tells the caller
 * whether an existing roster now needs regenerating.
 */
@Service
public class LeaveService {

    private static final Logger log = LoggerFactory.getLogger(LeaveService.class);

    private static final Set<String> DECISIONS = Set.of("APPROVED", "REJECTED");
    private static final Set<String> LEAVE_TYPES = Set.of("ANNUAL", "SICK", "UNPAID", "COMP_OFF");
    private static final int MAX_REQUEST_DAYS = 90;

    private final LeaveRequestRepository leaves;
    private final EmployeeRepository employees;
    private final PodRepository pods;
    private final RosterRepository rosters;
    private final ScopeGuard scopeGuard;
    private final CurrentUserService currentUsers;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final RosterRepairService repairs;
    private final EntityManager entityManager;

    public LeaveService(LeaveRequestRepository leaves, EmployeeRepository employees,
            PodRepository pods, RosterRepository rosters, ScopeGuard scopeGuard,
            CurrentUserService currentUsers, JdbcTemplate jdbc, AuditService audit,
            RosterRepairService repairs, EntityManager entityManager) {
        this.leaves = leaves;
        this.employees = employees;
        this.pods = pods;
        this.rosters = rosters;
        this.scopeGuard = scopeGuard;
        this.currentUsers = currentUsers;
        this.jdbc = jdbc;
        this.audit = audit;
        this.repairs = repairs;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<LeaveRow> list(YearMonth month) {
        currentUsers.require();
        Map<Long, Employee> byId = employees.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(Employee::getId, employee -> employee));
        Map<Long, Pod> podById = pods.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(Pod::getId, pod -> pod));
        return leaves.findAllByOrderByFromDateAscIdAsc().stream()
                .filter(leave -> month == null || overlaps(leave, month))
                .filter(leave -> {
                    Employee employee = byId.get(leave.getEmployeeId());
                    return employee != null && scopeGuard.canSeeEmployee(employee);
                })
                .map(leave -> toRow(leave, byId.get(leave.getEmployeeId()), podById))
                .toList();
    }

    @Transactional(readOnly = true)
    public LeaveImpact impact(YearMonth month) {
        currentUsers.require();
        Map<Long, Employee> byId = employees.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(Employee::getId, employee -> employee));
        Map<Long, Pod> podById = pods.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(Pod::getId, pod -> pod));

        List<LeaveRequest> relevant = leaves.findAllByOrderByFromDateAscIdAsc().stream()
                .filter(leave -> overlaps(leave, month))
                .filter(leave -> {
                    Employee employee = byId.get(leave.getEmployeeId());
                    return employee != null && scopeGuard.canSeeEmployee(employee);
                })
                .toList();

        Map<Long, List<LeaveRequest>> byEmployee = relevant.stream()
                .collect(Collectors.groupingBy(LeaveRequest::getEmployeeId,
                        LinkedHashMap::new, Collectors.toList()));

        List<EmployeeLeaveImpact> impacts = new ArrayList<>();
        int approvedPersonDays = 0;
        int pendingPersonDays = 0;
        for (Map.Entry<Long, List<LeaveRequest>> entry : byEmployee.entrySet()) {
            Employee employee = byId.get(entry.getKey());
            int approved = 0;
            int pending = 0;
            for (LeaveRequest leave : entry.getValue()) {
                int days = daysInMonth(leave, month);
                if ("APPROVED".equals(leave.getStatus())) {
                    approved += days;
                } else if ("PENDING".equals(leave.getStatus())) {
                    pending += days;
                }
            }
            approvedPersonDays += approved;
            pendingPersonDays += pending;
            Pod pod = employee == null ? null : podById.get(employee.getPodId());
            impacts.add(new EmployeeLeaveImpact(
                    entry.getKey(),
                    employee == null ? null : employee.getFullName(),
                    employee == null ? null : employee.getPodId(),
                    pod == null ? null : pod.getName(),
                    approved,
                    pending,
                    entry.getValue().stream()
                            .map(leave -> toRow(leave, employee, podById))
                            .toList()));
        }
        impacts.sort(Comparator.comparing(EmployeeLeaveImpact::employeeName,
                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));

        return new LeaveImpact(month.toString(), approvedPersonDays, pendingPersonDays, impacts);
    }

    /**
     * Creates a PENDING request. An employee may only request their own leave; a pod
     * lead or administrator may request it for somebody in their scope.
     */
    @Transactional
    public LeaveRow create(LeaveCreateRequest request) {
        CurrentUser user = currentUsers.require();
        Employee employee = resolveEmployee(user, request.employeeId());
        String type = request.leaveType().trim().toUpperCase(Locale.ROOT);
        if (!LEAVE_TYPES.contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Leave type must be one of " + LEAVE_TYPES);
        }
        LocalDate from = request.fromDate();
        LocalDate to = request.toDate();
        if (to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The end date cannot be before the start date");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_REQUEST_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "A single request cannot exceed " + MAX_REQUEST_DAYS + " days");
        }
        Integer overlap = jdbc.queryForObject("""
                select count(*) from leave_request
                where employee_id = ? and status in ('PENDING', 'APPROVED')
                  and from_date <= ? and to_date >= ?
                """, Integer.class, employee.getId(), to, from);
        if (overlap != null && overlap > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    employee.getFullName()
                            + " already has a pending or approved request overlapping these dates");
        }

        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    insert into leave_request
                        (employee_id, leave_type, from_date, to_date, reason, status)
                    values (?, ?, ?, ?, ?, 'PENDING')
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, employee.getId());
            statement.setString(2, type);
            statement.setObject(3, from);
            statement.setObject(4, to);
            statement.setString(5, blankToNull(request.reason()));
            return statement;
        }, keys);
        Number key = keys.getKey();
        if (key == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "The request was saved but its id could not be read");
        }
        long id = key.longValue();

        audit.record("LEAVE_REQUESTED", "leave_request", id, Map.of(
                "employeeId", employee.getId(),
                "type", type,
                "from", from.toString(),
                "to", to.toString()));

        LeaveRequest saved = leaves.findById(id).orElseThrow();
        Map<Long, Pod> podById = pods.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(Pod::getId, pod -> pod));
        return toRow(saved, employee, podById);
    }

    /**
     * Computes the impact of a proposed request without saving it. This is what lets the
     * UI say "this removes 3 rostered days, 2 of which are already at minimum coverage"
     * before a manager commits.
     */
    @Transactional(readOnly = true)
    public LeavePreview preview(LeaveCreateRequest request) {
        CurrentUser user = currentUsers.require();
        Employee employee = resolveEmployee(user, request.employeeId());
        LocalDate from = request.fromDate();
        LocalDate to = request.toDate();
        if (to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The end date cannot be before the start date");
        }

        int calendarDays = (int) ChronoUnit.DAYS.between(from, to) + 1;
        int weekdays = 0;
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            DayOfWeek dow = day.getDayOfWeek();
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) {
                weekdays++;
            }
        }
        List<String> months = monthsBetween(from, to).stream()
                .map(YearMonth::toString)
                .toList();

        List<Map<String, Object>> rows = jdbc.queryForList("""
                select rd.roster_id as rosterId,
                       rd.day as day,
                       rd.brand_process_id as brandProcessId,
                       rd.status as status,
                       r.status as rosterStatus,
                       b.code as brandCode,
                       p.code as processCode
                from roster_day rd
                join roster r on r.id = rd.roster_id
                left join brand_process bp on bp.id = rd.brand_process_id
                left join brand b on b.id = bp.brand_id
                left join process p on p.id = bp.process_id
                where rd.employee_id = ? and rd.day between ? and ?
                """, employee.getId(), from, to);

        int scheduledWorkingDays = 0;
        int coverageAtRisk = 0;
        boolean rosterExists = !rows.isEmpty();
        boolean publishedOverlap = false;
        Set<String> affected = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            if ("PUBLISHED".equals(row.get("rosterStatus"))) {
                publishedOverlap = true;
            }
            if (!"WORKING".equals(row.get("status"))) {
                continue;
            }
            scheduledWorkingDays++;
            Long brandProcessId = asLong(row.get("brandProcessId"));
            if (brandProcessId == null) {
                continue;
            }
            String brandCode = (String) row.get("brandCode");
            String processCode = (String) row.get("processCode");
            affected.add((brandCode == null ? "Brand" : brandCode) + "/"
                    + (processCode == null ? "Process" : processCode));
            Long rosterId = asLong(row.get("rosterId"));
            LocalDate day = asDate(row.get("day"));
            Integer covered = jdbc.queryForObject("""
                    select covered from roster_coverage
                    where roster_id = ? and brand_process_id = ? and day = ?
                    """, Integer.class, rosterId, brandProcessId, day);
            Integer required = jdbc.queryForObject("""
                    select required_headcount from roster_coverage
                    where roster_id = ? and brand_process_id = ? and day = ?
                    """, Integer.class, rosterId, brandProcessId, day);
            if (covered != null && required != null && covered <= required) {
                coverageAtRisk++;
            }
        }

        List<String> warnings = new ArrayList<>();
        if (months.size() > 1) {
            warnings.add("The range spans " + months.size() + " months: " + String.join(", ", months));
        }
        if (weekdays == 0) {
            warnings.add("The range contains only weekend days.");
        }
        if (rosterExists && scheduledWorkingDays > 0) {
            warnings.add(scheduledWorkingDays
                    + " rostered working day(s) fall in this range.");
        }
        if (coverageAtRisk > 0) {
            warnings.add(coverageAtRisk
                    + " of those day(s) are already at or below required coverage.");
        }
        if (publishedOverlap) {
            warnings.add("A published roster overlaps this range; approving will need a new version.");
        }

        return new LeavePreview(
                employee.getId(),
                from,
                to,
                calendarDays,
                weekdays,
                months,
                scheduledWorkingDays,
                coverageAtRisk,
                List.copyOf(affected),
                rosterExists,
                publishedOverlap,
                publishedOverlap || (rosterExists && scheduledWorkingDays > 0),
                warnings);
    }

    @Transactional
    public LeaveDecisionResult decide(long id, LeaveDecisionRequest request) {
        CurrentUser user = currentUsers.require();
        LeaveRequest leave = leaves.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Leave request " + id + " does not exist"));
        Employee employee = employees.findById(leave.getEmployeeId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "The employee for this leave request no longer exists"));
        scopeGuard.requireCanApprove(employee);
        /*
         * A manager with an employee record is still an employee for their own leave.
         * Without this guard a pod lead could approve their own request and the audit
         * trail would name the same person as requester and decision-maker.
         */
        if (user.employeeId() != null && user.employeeId().equals(leave.getEmployeeId())) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "You cannot decide your own leave request");
        }

        String status = request.status().toUpperCase(java.util.Locale.ROOT);
        if (!DECISIONS.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Decision must be APPROVED or REJECTED");
        }
        if (!"PENDING".equals(leave.getStatus()) && !"ESCALATED".equals(leave.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This request has already been decided");
        }

        boolean publishedOverlap = overlapsPublishedRoster(leave);
        int updated = jdbc.update("""
                update leave_request
                set status = ?, decided_by = ?, decided_at = now(), decision_note = ?,
                    override_blocker = ?
                where id = ? and status in ('PENDING', 'ESCALATED')
                """, status, user.id(), request.note(), publishedOverlap, id);
        if (updated == 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This request changed while you were deciding it; reload and try again");
        }

        audit.record("LEAVE_" + status, "leave_request", id, Map.of(
                "employeeId", employee.getId(),
                "from", leave.getFromDate().toString(),
                "to", leave.getToDate().toString(),
                "publishedOverlap", publishedOverlap));

        /*
         * The decision is written with JDBC for the optimistic guard. The entity loaded at
         * the start of this transaction still holds PENDING, so refresh it before shaping
         * the response; otherwise the caller is told the approval did not happen.
         */
        entityManager.refresh(leave);
        LeaveRequest reloaded = leave;
        Map<Long, Pod> podById = pods.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(Pod::getId, pod -> pod));
        boolean regenerationRecommended = "APPROVED".equals(status)
                && rosterExistsFor(leave);
        if (regenerationRecommended) {
            scheduleRepairAfterCommit(leave, id);
        }
        return new LeaveDecisionResult(toRow(reloaded, employee, podById), regenerationRecommended);
    }

    /**
     * Approving leave against a published roster must produce a repaired version, not
     * just a warning. The repair runs after the decision commits, so a failure to repair
     * can never roll the approval back; it is logged and the manager can retry the repair
     * endpoint. The repair diff carries the validator's relief suggestions, which is how
     * the person's shifts are offered to qualified backups.
     */
    private void scheduleRepairAfterCommit(LeaveRequest leave, long leaveId) {
        List<YearMonth> months = monthsBetween(leave.getFromDate(), leave.getToDate());
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (YearMonth month : months) {
                    try {
                        repairs.repairPublished(month,
                                "Leave request " + leaveId + " approved");
                    } catch (RuntimeException e) {
                        log.warn("Could not repair the published {} roster after leave {}: {}",
                                month, leaveId, e.getMessage());
                    }
                }
            }
        });
    }

    private boolean overlapsPublishedRoster(LeaveRequest leave) {
        for (YearMonth month : monthsBetween(leave.getFromDate(), leave.getToDate())) {
            for (Roster roster : rosters.findByRosterMonthOrderByVersionDesc(month.toString())) {
                if ("PUBLISHED".equals(roster.getStatus())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean rosterExistsFor(LeaveRequest leave) {
        for (YearMonth month : monthsBetween(leave.getFromDate(), leave.getToDate())) {
            if (!rosters.findByRosterMonthOrderByVersionDesc(month.toString()).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static List<YearMonth> monthsBetween(LocalDate from, LocalDate to) {
        List<YearMonth> months = new ArrayList<>();
        YearMonth current = YearMonth.from(from);
        YearMonth last = YearMonth.from(to);
        while (!current.isAfter(last)) {
            months.add(current);
            current = current.plusMonths(1);
        }
        return months;
    }

    private static boolean overlaps(LeaveRequest leave, YearMonth month) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        return !leave.getFromDate().isAfter(last) && !leave.getToDate().isBefore(first);
    }

    private static int daysInMonth(LeaveRequest leave, YearMonth month) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        LocalDate start = leave.getFromDate().isBefore(first) ? first : leave.getFromDate();
        LocalDate end = leave.getToDate().isAfter(last) ? last : leave.getToDate();
        if (start.isAfter(end)) {
            return 0;
        }
        return (int) ChronoUnit.DAYS.between(start, end) + 1;
    }

    private static LeaveRow toRow(LeaveRequest leave, Employee employee, Map<Long, Pod> podById) {
        Pod pod = employee == null ? null : podById.get(employee.getPodId());
        return new LeaveRow(
                leave.getId(),
                leave.getEmployeeId(),
                employee == null ? null : employee.getFullName(),
                employee == null ? null : employee.getPodId(),
                pod == null ? null : pod.getName(),
                leave.getLeaveType(),
                leave.getFromDate(),
                leave.getToDate(),
                leave.getReason(),
                leave.getStatus(),
                leave.getRequestedAt(),
                leave.getDecidedAt(),
                leave.getDecisionNote(),
                leave.getOverrideBlocker());
    }

    /** Kept for the UI: the same employee may have several requests in one month. */
    public static boolean sameEmployee(LeaveRequest leave, Long employeeId) {
        return Objects.equals(leave.getEmployeeId(), employeeId);
    }

    private Employee resolveEmployee(CurrentUser user, Long requestedEmployeeId) {
        Long target = requestedEmployeeId;
        if (user.isEmployee()) {
            if (user.employeeId() == null) {
                throw new ApiException(HttpStatus.FORBIDDEN,
                        "This account is not linked to an employee record");
            }
            if (target != null && !Objects.equals(target, user.employeeId())) {
                throw new ApiException(HttpStatus.FORBIDDEN,
                        "You can only request leave for yourself");
            }
            target = user.employeeId();
        }
        if (target == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "An employeeId is required");
        }
        final Long resolved = target;
        Employee employee = employees.findById(resolved)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Employee " + resolved + " does not exist"));
        if (!scopeGuard.canSeeEmployee(employee)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "That employee is outside your scope");
        }
        return employee;
    }

    private static Long asLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static LocalDate asDate(Object value) {
        if (value instanceof LocalDate day) {
            return day;
        }
        if (value instanceof java.sql.Date day) {
            return day.toLocalDate();
        }
        return LocalDate.parse(String.valueOf(value));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
