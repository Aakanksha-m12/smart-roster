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
import in.datastraw.roster.web.dto.LeaveDtos.LeaveDecisionRequest;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveDecisionResult;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveImpact;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveRow;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leave is the clearest example of the "change handling" requirement: approving a
 * request changes capacity, so the API records the decision and tells the caller
 * whether an existing roster now needs regenerating.
 */
@Service
public class LeaveService {

    private static final Set<String> DECISIONS = Set.of("APPROVED", "REJECTED");

    private final LeaveRequestRepository leaves;
    private final EmployeeRepository employees;
    private final PodRepository pods;
    private final RosterRepository rosters;
    private final ScopeGuard scopeGuard;
    private final CurrentUserService currentUsers;
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public LeaveService(LeaveRequestRepository leaves, EmployeeRepository employees,
            PodRepository pods, RosterRepository rosters, ScopeGuard scopeGuard,
            CurrentUserService currentUsers, JdbcTemplate jdbc, AuditService audit) {
        this.leaves = leaves;
        this.employees = employees;
        this.pods = pods;
        this.rosters = rosters;
        this.scopeGuard = scopeGuard;
        this.currentUsers = currentUsers;
        this.jdbc = jdbc;
        this.audit = audit;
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

        LeaveRequest reloaded = leaves.findById(id).orElseThrow();
        Map<Long, Pod> podById = pods.findAllByOrderByIdAsc().stream()
                .collect(Collectors.toMap(Pod::getId, pod -> pod));
        boolean regenerationRecommended = "APPROVED".equals(status)
                && rosterExistsFor(leave);
        return new LeaveDecisionResult(toRow(reloaded, employee, podById), regenerationRecommended);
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
}
