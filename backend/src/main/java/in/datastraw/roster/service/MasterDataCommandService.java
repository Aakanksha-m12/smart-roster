package in.datastraw.roster.service;

import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.AssignmentRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.BrandProcessCreateRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.BrandProcessSettingsRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.BrandRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.CalendarImpact;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.CoverageOverrideRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.EligibilityRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.EmployeeRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.HolidayRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.OperatingCalendarRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.PodRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.ProcessRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.WeeklyOffRequest;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The admin write side of master data.
 *
 * Every method validates references and enum values before touching SQL, then audits
 * the change. The tables are named by constants, never by request data, so the small
 * amount of string-built SQL cannot be steered by a caller.
 */
@Service
public class MasterDataCommandService {

    private static final Set<String> EMPLOYEE_STATUSES = Set.of("ACTIVE", "INACTIVE", "BENCH");
    private static final Set<String> EMPLOYMENT_TYPES = Set.of("FULL_TIME", "PART_TIME", "CONTRACT");
    private static final Set<String> BRAND_STATUSES = Set.of("LIVE", "ONBOARDING", "PAUSED");
    private static final Set<String> HOLIDAY_TYPES = Set.of("NATIONAL", "FESTIVAL", "REGIONAL", "COMPANY");
    private static final Set<String> WEEKLY_RULES = Set.of("ROLLING_7", "ONE_PER_ISO_WEEK");
    private static final Set<String> ELIGIBILITY_LEVELS = Set.of("PRIMARY", "TRAINED", "SHADOW");
    private static final String DEFAULT_TIMEZONE = "Asia/Kolkata";

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public MasterDataCommandService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- pods

    @Transactional
    public long createPod(PodRequest request) {
        requireEmployeeIfPresent(request.leadEmployeeId());
        String name = required(request.name(), "Pod name");
        long id = insert("""
                insert into pod (name, description, lead_employee_id)
                values (?, ?, ?)
                """, name, blankToNull(request.description()), request.leadEmployeeId());
        audit.record("MASTER_POD_CREATED", "pod", id, Map.of("name", name));
        return id;
    }

    @Transactional
    public void updatePod(long id, PodRequest request) {
        requireRow("pod", id, "Pod");
        requireEmployeeIfPresent(request.leadEmployeeId());
        jdbc.update("""
                update pod set name = ?, description = ?, lead_employee_id = ? where id = ?
                """, required(request.name(), "Pod name"), blankToNull(request.description()),
                request.leadEmployeeId(), id);
        audit.record("MASTER_POD_UPDATED", "pod", id, Map.of("name", request.name()));
    }

    @Transactional
    public void deletePod(long id) {
        requireRow("pod", id, "Pod");
        jdbc.update("delete from pod where id = ?", id);
        audit.record("MASTER_POD_DELETED", "pod", id, Map.of());
    }

    // -------------------------------------------------------------- brands

    @Transactional
    public long createBrand(BrandRequest request) {
        requirePodIfPresent(request.owningPodId());
        String code = required(request.code(), "Brand code").toUpperCase(Locale.ROOT);
        String name = required(request.name(), "Brand name");
        String status = enumOrDefault(request.status(), "Brand status", BRAND_STATUSES, "LIVE");
        String timezone = defaultIfBlank(request.timezone(), DEFAULT_TIMEZONE);
        long id = insert("""
                insert into brand (code, name, owning_pod_id, timezone, status)
                values (?, ?, ?, ?, ?)
                """, code, name, request.owningPodId(), timezone, status);
        audit.record("MASTER_BRAND_CREATED", "brand", id, Map.of("code", code));
        return id;
    }

    @Transactional
    public void updateBrand(long id, BrandRequest request) {
        requireRow("brand", id, "Brand");
        requirePodIfPresent(request.owningPodId());
        jdbc.update("""
                update brand set code = ?, name = ?, owning_pod_id = ?, timezone = ?, status = ?
                where id = ?
                """, required(request.code(), "Brand code").toUpperCase(Locale.ROOT),
                required(request.name(), "Brand name"), request.owningPodId(),
                defaultIfBlank(request.timezone(), DEFAULT_TIMEZONE),
                enumOrDefault(request.status(), "Brand status", BRAND_STATUSES, "LIVE"), id);
        audit.record("MASTER_BRAND_UPDATED", "brand", id, Map.of("code", request.code()));
    }

    @Transactional
    public void deleteBrand(long id) {
        requireRow("brand", id, "Brand");
        jdbc.update("delete from brand where id = ?", id);
        audit.record("MASTER_BRAND_DELETED", "brand", id, Map.of());
    }

    // ------------------------------------------------------------ processes

    @Transactional
    public long createProcess(ProcessRequest request) {
        String code = required(request.code(), "Process code").toUpperCase(Locale.ROOT);
        String name = required(request.name(), "Process name");
        long id = insert("""
                insert into process (code, name, description) values (?, ?, ?)
                """, code, name, blankToNull(request.description()));
        audit.record("MASTER_PROCESS_CREATED", "process", id, Map.of("code", code));
        return id;
    }

    @Transactional
    public void updateProcess(long id, ProcessRequest request) {
        requireRow("process", id, "Process");
        jdbc.update("""
                update process set code = ?, name = ?, description = ? where id = ?
                """, required(request.code(), "Process code").toUpperCase(Locale.ROOT),
                required(request.name(), "Process name"), blankToNull(request.description()), id);
        audit.record("MASTER_PROCESS_UPDATED", "process", id, Map.of("code", request.code()));
    }

    @Transactional
    public void deleteProcess(long id) {
        requireRow("process", id, "Process");
        Integer brandProcesses = jdbc.queryForObject(
                "select count(*) from brand_process where process_id = ?", Integer.class, id);
        if (brandProcesses != null && brandProcesses > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This process is used by " + brandProcesses
                            + " brand-process(es); remove those before deleting it");
        }
        jdbc.update("delete from process where id = ?", id);
        audit.record("MASTER_PROCESS_DELETED", "process", id, Map.of());
    }

    // ------------------------------------------------------------ employees

    @Transactional
    public long createEmployee(EmployeeRequest request) {
        requireRow("pod", request.podId(), "Pod");
        String code = required(request.code(), "Employee code").toUpperCase(Locale.ROOT);
        String email = required(request.email(), "Email").toLowerCase(Locale.ROOT);
        String status = enumOrDefault(request.status(), "Employee status", EMPLOYEE_STATUSES, "ACTIVE");
        String type = enumOrDefault(request.employmentType(), "Employment type",
                EMPLOYMENT_TYPES, "FULL_TIME");
        long id = insert("""
                insert into employee
                    (code, full_name, email, pod_id, role_title, employment_type, status, joined_on)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, code, required(request.fullName(), "Full name"), email, request.podId(),
                blankToNull(request.roleTitle()), type, status, request.joinedOn());
        audit.record("MASTER_EMPLOYEE_CREATED", "employee", id, Map.of("code", code));
        return id;
    }

    @Transactional
    public void updateEmployee(long id, EmployeeRequest request) {
        requireRow("employee", id, "Employee");
        requireRow("pod", request.podId(), "Pod");
        jdbc.update("""
                update employee
                set code = ?, full_name = ?, email = ?, pod_id = ?, role_title = ?,
                    employment_type = ?, status = ?, joined_on = ?
                where id = ?
                """, required(request.code(), "Employee code").toUpperCase(Locale.ROOT),
                required(request.fullName(), "Full name"),
                required(request.email(), "Email").toLowerCase(Locale.ROOT), request.podId(),
                blankToNull(request.roleTitle()),
                enumOrDefault(request.employmentType(), "Employment type",
                        EMPLOYMENT_TYPES, "FULL_TIME"),
                enumOrDefault(request.status(), "Employee status", EMPLOYEE_STATUSES, "ACTIVE"),
                request.joinedOn(), id);
        audit.record("MASTER_EMPLOYEE_UPDATED", "employee", id, Map.of("code", request.code()));
    }

    @Transactional
    public void deleteEmployee(long id) {
        requireRow("employee", id, "Employee");
        jdbc.update("delete from employee where id = ?", id);
        audit.record("MASTER_EMPLOYEE_DELETED", "employee", id, Map.of());
    }

    // ---------------------------------------------------------- assignments

    @Transactional
    public long createAssignment(AssignmentRequest request) {
        requireRow("employee", request.employeeId(), "Employee");
        requireRow("brand_process", request.brandProcessId(), "Brand-process");
        validateDates(request.effectiveFrom(), request.effectiveTo());
        requireNoAssignmentOverlap(request, null);
        long id = insert("""
                insert into assignment
                    (employee_id, brand_process_id, allocation_pct, is_primary,
                     effective_from, effective_to)
                values (?, ?, ?, ?, ?, ?)
                """, request.employeeId(), request.brandProcessId(), request.allocationPct(),
                Boolean.TRUE.equals(request.primary()), request.effectiveFrom(),
                request.effectiveTo());
        auditAllocation(request, id, null);
        return id;
    }

    @Transactional
    public void updateAssignment(long id, AssignmentRequest request) {
        requireRow("assignment", id, "Assignment");
        requireRow("employee", request.employeeId(), "Employee");
        requireRow("brand_process", request.brandProcessId(), "Brand-process");
        validateDates(request.effectiveFrom(), request.effectiveTo());
        requireNoAssignmentOverlap(request, id);
        jdbc.update("""
                update assignment
                set employee_id = ?, brand_process_id = ?, allocation_pct = ?, is_primary = ?,
                    effective_from = ?, effective_to = ?
                where id = ?
                """, request.employeeId(), request.brandProcessId(), request.allocationPct(),
                Boolean.TRUE.equals(request.primary()), request.effectiveFrom(),
                request.effectiveTo(), id);
        auditAllocation(request, id, id);
    }

    @Transactional
    public void deleteAssignment(long id) {
        requireRow("assignment", id, "Assignment");
        jdbc.update("delete from assignment where id = ?", id);
        audit.record("MASTER_ASSIGNMENT_DELETED", "assignment", id, Map.of());
    }

    // ------------------------------------------------------------ holidays

    @Transactional
    public long createHoliday(HolidayRequest request) {
        requireBrandIfPresent(request.brandId());
        String name = required(request.name(), "Holiday name");
        String type = enumOrDefault(request.holidayType(), "Holiday type", HOLIDAY_TYPES, "NATIONAL");
        requireNoHolidayClash(request.day(), request.brandId(), null);
        long id = insert("""
                insert into public_holiday (day, name, festival_group, holiday_type, brand_id)
                values (?, ?, ?, ?, ?)
                """, request.day(), name, blankToNull(request.festivalGroup()), type,
                request.brandId());
        audit.record("MASTER_HOLIDAY_CREATED", "public_holiday", id, Map.of(
                "day", request.day().toString(), "name", name));
        return id;
    }

    @Transactional
    public void updateHoliday(long id, HolidayRequest request) {
        requireRow("public_holiday", id, "Holiday");
        requireBrandIfPresent(request.brandId());
        requireNoHolidayClash(request.day(), request.brandId(), id);
        jdbc.update("""
                update public_holiday
                set day = ?, name = ?, festival_group = ?, holiday_type = ?, brand_id = ?
                where id = ?
                """, request.day(), required(request.name(), "Holiday name"),
                blankToNull(request.festivalGroup()),
                enumOrDefault(request.holidayType(), "Holiday type", HOLIDAY_TYPES, "NATIONAL"),
                request.brandId(), id);
        audit.record("MASTER_HOLIDAY_UPDATED", "public_holiday", id, Map.of(
                "day", request.day().toString()));
    }

    @Transactional
    public void deleteHoliday(long id) {
        requireRow("public_holiday", id, "Holiday");
        jdbc.update("delete from public_holiday where id = ?", id);
        audit.record("MASTER_HOLIDAY_DELETED", "public_holiday", id, Map.of());
    }

    // ------------------------------------------------------ weekly-off policy

    @Transactional
    public void upsertWeeklyOff(long employeeId, WeeklyOffRequest request) {
        requireRow("employee", employeeId, "Employee");
        String rule = enumOrDefault(request.rule(), "Weekly-off rule", WEEKLY_RULES, "ROLLING_7");
        int offs = request.offsPerWeek() == null ? 1 : request.offsPerWeek();
        String preferred = defaultIfBlank(request.preferredDays(), "SUN").toUpperCase(Locale.ROOT);
        boolean flexible = request.flexible() == null || request.flexible();
        jdbc.update("""
                insert into weekly_off_policy
                    (employee_id, rule, offs_per_week, preferred_days, flexible)
                values (?, ?, ?, ?, ?)
                on duplicate key update
                    rule = values(rule),
                    offs_per_week = values(offs_per_week),
                    preferred_days = values(preferred_days),
                    flexible = values(flexible)
                """, employeeId, rule, offs, preferred, flexible);
        audit.record("MASTER_WEEKLY_OFF_UPDATED", "weekly_off_policy", employeeId, Map.of(
                "rule", rule, "offsPerWeek", offs));
    }

    // -------------------------------------------------- brand-process settings

    @Transactional
    public void updateBrandProcess(long id, BrandProcessSettingsRequest request) {
        requireRow("brand_process", id, "Brand-process");
        requireCalendarIfPresent(request.operatingCalendarId());
        if (request.minHeadcount() != null) {
            jdbc.update("update brand_process set min_headcount = ? where id = ?",
                    request.minHeadcount(), id);
        }
        if (request.priority() != null) {
            jdbc.update("update brand_process set priority = ? where id = ?",
                    request.priority(), id);
        }
        if (request.operatingCalendarId() != null) {
            jdbc.update("update brand_process set operating_calendar_id = ? where id = ?",
                    request.operatingCalendarId(), id);
        }
        if (request.active() != null) {
            jdbc.update("update brand_process set active = ? where id = ?",
                    request.active(), id);
        }
        audit.record("MASTER_BRAND_PROCESS_UPDATED", "brand_process", id, Map.of(
                "minHeadcount", request.minHeadcount() == null ? "unchanged" : request.minHeadcount(),
                "priority", request.priority() == null ? "unchanged" : request.priority(),
                "calendarId", request.operatingCalendarId() == null
                        ? "unchanged" : request.operatingCalendarId(),
                "active", request.active() == null ? "unchanged" : request.active()));
    }

    // ------------------------------------------------- operating calendars

    @Transactional
    public long createOperatingCalendar(OperatingCalendarRequest request) {
        String code = required(request.code(), "Calendar code").toUpperCase(Locale.ROOT);
        try {
            long id = insert("""
                    insert into operating_calendar
                        (code, name, weekday_mask, works_on_public_holiday)
                    values (?, ?, ?, ?)
                    """, code, required(request.name(), "Calendar name"), request.weekdayMask(),
                    request.worksOnPublicHoliday() == null || request.worksOnPublicHoliday());
            audit.record("MASTER_CALENDAR_CREATED", "operating_calendar", id, Map.of(
                    "code", code, "weekdayMask", request.weekdayMask()));
            return id;
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "An operating calendar with code " + code + " already exists");
        }
    }

    @Transactional
    public void updateOperatingCalendar(long id, OperatingCalendarRequest request) {
        requireRow("operating_calendar", id, "Calendar");
        jdbc.update("""
                update operating_calendar
                set code = ?, name = ?, weekday_mask = ?, works_on_public_holiday = ?
                where id = ?
                """, required(request.code(), "Calendar code").toUpperCase(Locale.ROOT),
                required(request.name(), "Calendar name"), request.weekdayMask(),
                request.worksOnPublicHoliday() == null || request.worksOnPublicHoliday(), id);
        audit.record("MASTER_CALENDAR_UPDATED", "operating_calendar", id, Map.of(
                "code", request.code(), "weekdayMask", request.weekdayMask()));
    }

    @Transactional
    public void deleteOperatingCalendar(long id) {
        requireRow("operating_calendar", id, "Calendar");
        Integer used = jdbc.queryForObject(
                "select count(*) from brand_process where operating_calendar_id = ?",
                Integer.class, id);
        if (used != null && used > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This calendar is used by " + used
                            + " brand-process(es); move them to another calendar first");
        }
        jdbc.update("delete from operating_calendar where id = ?", id);
        audit.record("MASTER_CALENDAR_DELETED", "operating_calendar", id, Map.of());
    }

    /**
     * What changing a calendar would touch, before the change is saved. It counts the
     * brand-processes that use it and the published working days that would be
     * re-checked, so an edit is never a blind switch.
     */
    @Transactional(readOnly = true)
    public CalendarImpact calendarImpact(long id) {
        requireRow("operating_calendar", id, "Calendar");
        Map<String, Object> calendar = jdbc.queryForMap("""
                select code, name from operating_calendar where id = ?
                """, id);
        List<Long> brandProcessIds = jdbc.queryForList("""
                select id from brand_process where operating_calendar_id = ? order by id
                """, Long.class, id);
        Long publishedWorkingDays = null;
        if (!brandProcessIds.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(
                    brandProcessIds.size(), "?"));
            Object[] args = brandProcessIds.toArray();
            publishedWorkingDays = jdbc.queryForObject("""
                    select count(*) from roster_day rd
                    join roster r on r.id = rd.roster_id
                    where r.status = 'PUBLISHED' and rd.status = 'WORKING'
                      and rd.brand_process_id in (%s)
                    """.formatted(placeholders), Long.class, args);
        }
        List<String> warnings = new ArrayList<>();
        if (!brandProcessIds.isEmpty()) {
            warnings.add(brandProcessIds.size()
                    + " brand-process(es) use this calendar and will be re-evaluated on the "
                    + "next generation or repair");
        }
        if (publishedWorkingDays != null && publishedWorkingDays > 0) {
            warnings.add(publishedWorkingDays
                    + " working day(s) on published rosters would no longer match this calendar");
        }
        if (warnings.isEmpty()) {
            warnings.add("No brand-process uses this calendar; the change is safe");
        }
        return new CalendarImpact(id, (String) calendar.get("code"),
                (String) calendar.get("name"), brandProcessIds.size(), brandProcessIds,
                publishedWorkingDays == null ? 0 : publishedWorkingDays, List.copyOf(warnings));
    }

    // ---------------------------------------------------- brand-process create

    @Transactional
    public long createBrandProcess(BrandProcessCreateRequest request) {
        requireRow("brand", request.brandId(), "Brand");
        requireRow("process", request.processId(), "Process");
        requireRow("operating_calendar", request.operatingCalendarId(), "Calendar");
        try {
            long id = insert("""
                    insert into brand_process
                        (brand_id, process_id, operating_calendar_id, min_headcount, priority)
                    values (?, ?, ?, ?, ?)
                    """, request.brandId(), request.processId(), request.operatingCalendarId(),
                    request.minHeadcount() == null ? 1 : request.minHeadcount(),
                    request.priority() == null ? 100 : request.priority());
            audit.record("MASTER_BRAND_PROCESS_CREATED", "brand_process", id, Map.of(
                    "brandId", request.brandId(), "processId", request.processId()));
            return id;
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "That brand already runs this process");
        }
    }

    /**
     * Deleting a process that people are assigned to would silently remove their work.
     * The database would refuse it through a foreign key anyway; the check here turns
     * that into an explanation the manager can act on.
     */
    @Transactional
    public void deleteBrandProcess(long id) {
        requireRow("brand_process", id, "Brand-process");
        Integer assignments = jdbc.queryForObject(
                "select count(*) from assignment where brand_process_id = ?", Integer.class, id);
        if (assignments != null && assignments > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This brand-process has " + assignments
                            + " assignment(s); move those people to another process first");
        }
        Integer rosterRows = jdbc.queryForObject(
                "select count(*) from roster_day where brand_process_id = ?", Integer.class, id);
        if (rosterRows != null && rosterRows > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This brand-process appears in " + rosterRows
                            + " roster day(s); archive those rosters before deleting it");
        }
        jdbc.update("delete from brand_process where id = ?", id);
        audit.record("MASTER_BRAND_PROCESS_DELETED", "brand_process", id, Map.of());
    }

    // ---------------------------------------------------- coverage overrides

    @Transactional
    public void upsertCoverageOverride(CoverageOverrideRequest request) {
        requireRow("brand_process", request.brandProcessId(), "Brand-process");
        requireOpenDay(request.brandProcessId(), request.day());
        jdbc.update("""
                insert into coverage_override
                    (brand_process_id, day, required_headcount, reason)
                values (?, ?, ?, ?)
                on duplicate key update
                    required_headcount = values(required_headcount),
                    reason = values(reason)
                """, request.brandProcessId(), request.day(), request.requiredHeadcount(),
                blankToNull(request.reason()));
        audit.record("MASTER_COVERAGE_OVERRIDE_SET", "coverage_override",
                request.brandProcessId(), Map.of(
                        "day", request.day().toString(),
                        "requiredHeadcount", request.requiredHeadcount()));
    }

    @Transactional
    public void deleteCoverageOverride(long brandProcessId, LocalDate day) {
        int deleted = jdbc.update("""
                delete from coverage_override where brand_process_id = ? and day = ?
                """, brandProcessId, day);
        if (deleted == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND,
                    "No coverage override exists for that process and day");
        }
        audit.record("MASTER_COVERAGE_OVERRIDE_DELETED", "coverage_override",
                brandProcessId, Map.of("day", day.toString()));
    }

    // ----------------------------------------------------------- eligibility

    @Transactional
    public long createEligibility(EligibilityRequest request) {
        requireRow("employee", request.employeeId(), "Employee");
        requireRow("process", request.processId(), "Process");
        String level = enumOrDefault(request.level(), "Eligibility level",
                ELIGIBILITY_LEVELS, "TRAINED");
        try {
            long id = insert("""
                    insert into employee_eligibility (employee_id, process_id, level)
                    values (?, ?, ?)
                    """, request.employeeId(), request.processId(), level);
            audit.record("MASTER_ELIGIBILITY_CREATED", "employee_eligibility", id, Map.of(
                    "employeeId", request.employeeId(),
                    "processId", request.processId(),
                    "level", level));
            return id;
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "That employee is already eligible for this process");
        }
    }

    @Transactional
    public long updateEligibility(long id, EligibilityRequest request) {
        requireRow("employee_eligibility", id, "Eligibility link");
        requireRow("employee", request.employeeId(), "Employee");
        requireRow("process", request.processId(), "Process");
        String level = enumOrDefault(request.level(), "Eligibility level",
                ELIGIBILITY_LEVELS, "TRAINED");
        try {
            jdbc.update("""
                    update employee_eligibility
                    set employee_id = ?, process_id = ?, level = ?
                    where id = ?
                    """, request.employeeId(), request.processId(), level, id);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "That employee is already eligible for this process");
        }
        audit.record("MASTER_ELIGIBILITY_UPDATED", "employee_eligibility", id, Map.of(
                "employeeId", request.employeeId(),
                "processId", request.processId(),
                "level", level));
        return id;
    }

    @Transactional
    public void deleteEligibility(long id) {
        requireRow("employee_eligibility", id, "Eligibility link");
        jdbc.update("delete from employee_eligibility where id = ?", id);
        audit.record("MASTER_ELIGIBILITY_DELETED", "employee_eligibility", id, Map.of());
    }

    // -------------------------------------------------------------- helpers

    /**
     * Two live assignments for the same employee and process are a double booking, not a
     * soft target. Allocation above 100 is allowed on purpose - it is a planning target -
     * but it is recorded so over-allocation is visible rather than silent.
     */
    private void requireNoAssignmentOverlap(AssignmentRequest request, Long ignoreId) {
        LocalDate from = request.effectiveFrom();
        LocalDate to = request.effectiveTo() == null ? LocalDate.of(9999, 12, 31)
                : request.effectiveTo();
        Integer overlaps = jdbc.queryForObject("""
                select count(*) from assignment
                where employee_id = ? and brand_process_id = ?
                  and effective_from <= ?
                  and (effective_to is null or effective_to >= ?)
                  and (? is null or id <> ?)
                """, Integer.class, request.employeeId(), request.brandProcessId(), to, from,
                ignoreId, ignoreId);
        if (overlaps != null && overlaps > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This employee already has an overlapping assignment to that process");
        }
    }

    private void auditAllocation(AssignmentRequest request, long id, Long ignoreId) {
        Integer total = jdbc.queryForObject("""
                select coalesce(sum(allocation_pct), 0) from assignment
                where employee_id = ?
                  and effective_from <= ?
                  and (effective_to is null or effective_to >= ?)
                  and (? is null or id <> ?)
                """, Integer.class, request.employeeId(),
                request.effectiveTo() == null ? LocalDate.of(9999, 12, 31)
                        : request.effectiveTo(),
                request.effectiveFrom(), ignoreId, ignoreId);
        int allocation = total == null ? 0 : total;
        audit.record("MASTER_ASSIGNMENT_SAVED", "assignment", id, Map.of(
                "employeeId", request.employeeId(),
                "brandProcessId", request.brandProcessId(),
                "allocationPct", request.allocationPct(),
                "overlappingAllocationPct", allocation,
                "overAllocated", allocation > 100));
    }

    private void requireOpenDay(long brandProcessId, LocalDate day) {
        Map<String, Object> row = jdbc.queryForMap("""
                select oc.weekday_mask as weekdayMask,
                       oc.works_on_public_holiday as worksOnHoliday,
                       bp.brand_id as brandId
                from brand_process bp
                join operating_calendar oc on oc.id = bp.operating_calendar_id
                where bp.id = ?
                """, brandProcessId);
        int mask = ((Number) row.get("weekdayMask")).intValue();
        int bit = 1 << (day.getDayOfWeek().getValue() - 1);
        if ((mask & bit) == 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "This process is closed on " + day.getDayOfWeek()
                            + "; an override cannot add demand to a closed day");
        }
        boolean worksOnHoliday = asBoolean(row.get("worksOnHoliday"));
        Long brandId = row.get("brandId") == null ? null
                : ((Number) row.get("brandId")).longValue();
        Integer holidays = jdbc.queryForObject("""
                select count(*) from public_holiday
                where day = ? and (brand_id is null or brand_id = ?)
                """, Integer.class, day, brandId);
        if (!worksOnHoliday && holidays != null && holidays > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "This process does not operate on the public holiday " + day
                            + "; an override cannot add demand to a closed day");
        }
    }

    private static boolean asBoolean(Object value) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        return value instanceof Number number && number.intValue() != 0;
    }

    private long insert(String sql, Object... args) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement =
                    connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int index = 0; index < args.length; index++) {
                statement.setObject(index + 1, args[index]);
            }
            return statement;
        }, keys);
        Number key = keys.getKey();
        if (key == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "The record was saved but its id could not be read");
        }
        return key.longValue();
    }

    private void requireRow(String table, long id, String label) {
        Integer count = jdbc.queryForObject(
                "select count(*) from " + table + " where id = ?", Integer.class, id);
        if (count == null || count == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, label + " " + id + " does not exist");
        }
    }

    private void requirePodIfPresent(Long id) {
        if (id != null) {
            requireRow("pod", id, "Pod");
        }
    }

    private void requireEmployeeIfPresent(Long id) {
        if (id != null) {
            requireRow("employee", id, "Employee");
        }
    }

    private void requireBrandIfPresent(Long id) {
        if (id != null) {
            requireRow("brand", id, "Brand");
        }
    }

    private void requireCalendarIfPresent(Long id) {
        if (id != null) {
            requireRow("operating_calendar", id, "Calendar");
        }
    }

    private void requireNoHolidayClash(LocalDate day, Long brandId, Long ignoreId) {
        Integer count = jdbc.queryForObject("""
                select count(*) from public_holiday
                where day = ? and brand_id <=> ? and (? is null or id <> ?)
                """, Integer.class, day, brandId, ignoreId, ignoreId);
        if (count != null && count > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "A holiday already exists on " + day + " for that scope");
        }
    }

    private static void validateDates(LocalDate from, LocalDate to) {
        if (from == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "An effective-from date is required");
        }
        if (to != null && to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The effective-to date cannot be before the effective-from date");
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, field + " is required");
        }
        return value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String enumOrDefault(String value, String field, Set<String> allowed,
            String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String upper = value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(upper)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    field + " must be one of " + allowed);
        }
        return upper;
    }
}
