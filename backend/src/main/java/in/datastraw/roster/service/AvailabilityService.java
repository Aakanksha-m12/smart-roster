package in.datastraw.roster.service;

import in.datastraw.roster.domain.AvailabilityBlock;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.repository.AvailabilityBlockRepository;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.security.ScopeGuard;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityPreview;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityRequest;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityResult;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityRow;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Availability blocks are planned unavailability: training, meetings, personal time.
 *
 * They are deliberately separate from leave because they need no approval and no balance.
 * The scheduling engine already treats a block exactly like a leave day, so this service
 * only owns the workflow and the scope rules.
 */
@Service
public class AvailabilityService {

    private static final Set<String> KINDS = Set.of("TRAINING", "MEETING", "PERSONAL", "OTHER");
    private static final int MAX_BLOCK_DAYS = 90;

    private final AvailabilityBlockRepository blocks;
    private final EmployeeRepository employees;
    private final RosterRepository rosters;
    private final ScopeGuard scopeGuard;
    private final CurrentUserService currentUsers;
    private final MasterDataLookup lookup;
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public AvailabilityService(AvailabilityBlockRepository blocks, EmployeeRepository employees,
            RosterRepository rosters, ScopeGuard scopeGuard, CurrentUserService currentUsers,
            MasterDataLookup lookup, JdbcTemplate jdbc, AuditService audit) {
        this.blocks = blocks;
        this.employees = employees;
        this.rosters = rosters;
        this.scopeGuard = scopeGuard;
        this.currentUsers = currentUsers;
        this.lookup = lookup;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<AvailabilityRow> list(YearMonth month) {
        CurrentUser user = currentUsers.require();
        MasterDataLookup.Snapshot snapshot = lookup.load(user);
        StringBuilder sql = new StringBuilder("""
                select b.id, b.employee_id, b.from_date, b.to_date, b.kind, b.note
                from availability_block b
                """);
        List<Object> args = new ArrayList<>();
        if (month != null) {
            sql.append(" where b.from_date <= ? and b.to_date >= ?");
            args.add(month.atEndOfMonth());
            args.add(month.atDay(1));
        }
        sql.append(" order by b.from_date, b.id");

        return jdbc.query(sql.toString(), (rs, rowNum) -> {
            LocalDate from = rs.getObject("from_date", LocalDate.class);
            LocalDate to = rs.getObject("to_date", LocalDate.class);
            long employeeId = rs.getLong("employee_id");
            return new AvailabilityRow(
                    rs.getLong("id"),
                    employeeId,
                    snapshot.employeeName(employeeId),
                    snapshot.employeeById().get(employeeId) == null
                            ? null : snapshot.employeeById().get(employeeId).getPodId(),
                    snapshot.podName(snapshot.employeeById().get(employeeId) == null
                            ? null : snapshot.employeeById().get(employeeId).getPodId()),
                    from,
                    to,
                    rs.getString("kind"),
                    rs.getString("note"),
                    (int) ChronoUnit.DAYS.between(from, to) + 1);
        }, args.toArray()).stream()
                .filter(row -> snapshot.visibleEmployeeIds().contains(row.employeeId()))
                .toList();
    }

    @Transactional
    public AvailabilityResult create(AvailabilityRequest request) {
        CurrentUser user = currentUsers.require();
        Employee employee = resolveEmployee(user, request.employeeId());
        Values values = validate(request);
        assertNoOverlap(employee.getId(), values.from(), values.to(), null);

        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    insert into availability_block
                        (employee_id, from_date, to_date, kind, note)
                    values (?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, employee.getId());
            statement.setObject(2, values.from());
            statement.setObject(3, values.to());
            statement.setString(4, values.kind());
            statement.setString(5, values.note());
            return statement;
        }, keys);
        Number key = keys.getKey();
        if (key == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "The block was saved but its id could not be read");
        }
        long id = key.longValue();

        audit.record("AVAILABILITY_BLOCKED", "availability_block", id, Map.of(
                "employeeId", employee.getId(),
                "from", values.from().toString(),
                "to", values.to().toString(),
                "kind", values.kind()));
        MasterDataLookup.Snapshot snapshot = lookup.load(user);
        AvailabilityBlock saved = blocks.findById(id).orElseThrow();
        return new AvailabilityResult(toRow(saved, snapshot), rosterExists(values));
    }

    @Transactional
    public AvailabilityResult update(long id, AvailabilityRequest request) {
        CurrentUser user = currentUsers.require();
        AvailabilityBlock existing = blocks.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Availability block " + id + " does not exist"));
        Employee employee = resolveEmployee(user, existing.getEmployeeId());
        if (request.employeeId() != null
                && !Objects.equals(request.employeeId(), employee.getId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Create a new block instead of moving one to another employee.");
        }
        Values values = validate(request);
        assertNoOverlap(employee.getId(), values.from(), values.to(), id);

        jdbc.update("""
                update availability_block
                set from_date = ?, to_date = ?, kind = ?, note = ?
                where id = ?
                """, values.from(), values.to(), values.kind(), values.note(), id);

        audit.record("AVAILABILITY_UPDATED", "availability_block", id, Map.of(
                "employeeId", employee.getId(),
                "from", values.from().toString(),
                "to", values.to().toString(),
                "kind", values.kind()));
        MasterDataLookup.Snapshot snapshot = lookup.load(user);
        AvailabilityBlock saved = blocks.findById(id).orElseThrow();
        return new AvailabilityResult(toRow(saved, snapshot), rosterExists(values));
    }

    @Transactional
    public void delete(long id) {
        CurrentUser user = currentUsers.require();
        AvailabilityBlock existing = blocks.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Availability block " + id + " does not exist"));
        Employee employee = resolveEmployee(user, existing.getEmployeeId());
        blocks.deleteById(id);
        audit.record("AVAILABILITY_REMOVED", "availability_block", id, Map.of(
                "employeeId", employee.getId(),
                "from", existing.getFromDate().toString(),
                "to", existing.getToDate().toString()));
    }

    @Transactional(readOnly = true)
    public AvailabilityPreview preview(AvailabilityRequest request) {
        CurrentUser user = currentUsers.require();
        Employee employee = resolveEmployee(user, request.employeeId());
        Values values = validate(request);
        LocalDate from = values.from();
        LocalDate to = values.to();

        int calendarDays = (int) ChronoUnit.DAYS.between(from, to) + 1;
        int weekdays = 0;
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            DayOfWeek dow = day.getDayOfWeek();
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) {
                weekdays++;
            }
        }
        List<String> months = monthsBetween(from, to).stream().map(YearMonth::toString).toList();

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
            warnings.add("A published roster overlaps this range; repair the affected month "
                    + "after saving so the block is respected.");
        }

        return new AvailabilityPreview(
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

    private Values validate(AvailabilityRequest request) {
        String kind = request.kind().trim().toUpperCase(Locale.ROOT);
        if (!KINDS.contains(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Kind must be one of " + KINDS);
        }
        LocalDate from = request.fromDate();
        LocalDate to = request.toDate();
        if (from == null || to == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Choose both a start and an end date");
        }
        if (to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The end date cannot be before the start date");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_BLOCK_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "A single block cannot exceed " + MAX_BLOCK_DAYS + " days");
        }
        return new Values(from, to, kind, blankToNull(request.note()));
    }

    private void assertNoOverlap(long employeeId, LocalDate from, LocalDate to, Long excludeId) {
        Integer count = jdbc.queryForObject("""
                select count(*) from availability_block
                where employee_id = ? and from_date <= ? and to_date >= ?
                  and (? is null or id <> ?)
                """, Integer.class, employeeId, to, from, excludeId, excludeId);
        if (count != null && count > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This employee already has an availability block overlapping those dates.");
        }
    }

    private boolean rosterExists(Values values) {
        for (YearMonth month : monthsBetween(values.from(), values.to())) {
            if (!rosters.findByRosterMonthOrderByVersionDesc(month.toString()).isEmpty()) {
                return true;
            }
        }
        return false;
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
                        "You can only manage your own availability");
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
            throw new ApiException(HttpStatus.FORBIDDEN, "That employee is outside your scope");
        }
        return employee;
    }

    private AvailabilityRow toRow(AvailabilityBlock block, MasterDataLookup.Snapshot snapshot) {
        Employee employee = snapshot.employeeById().get(block.getEmployeeId());
        Long podId = employee == null ? null : employee.getPodId();
        return new AvailabilityRow(
                block.getId(),
                block.getEmployeeId(),
                employee == null ? null : employee.getFullName(),
                podId,
                snapshot.podName(podId),
                block.getFromDate(),
                block.getToDate(),
                block.getKind(),
                block.getNote(),
                (int) ChronoUnit.DAYS.between(block.getFromDate(), block.getToDate()) + 1);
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

    private record Values(LocalDate from, LocalDate to, String kind, String note) {
    }
}
