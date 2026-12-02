package in.datastraw.roster.service;

import in.datastraw.roster.domain.BrandProcess;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterCoverage;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RestRules;
import in.datastraw.roster.repository.BrandProcessRepository;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.RosterCoverageRepository;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.security.ScopeGuard;
import in.datastraw.roster.service.RosterPipelineService.PipelineResult;
import in.datastraw.roster.service.RosterPersistenceService.PersistedRoster;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.RosterDtos.CellEditRequest;
import in.datastraw.roster.web.dto.RosterDtos.CellEditResult;
import in.datastraw.roster.web.dto.RosterDtos.CellRow;
import in.datastraw.roster.web.dto.RosterDtos.ConflictDto;
import in.datastraw.roster.web.dto.RosterDtos.ConflictReport;
import in.datastraw.roster.web.dto.RosterDtos.CoverageSummary;
import in.datastraw.roster.web.dto.RosterDtos.GenerateResult;
import in.datastraw.roster.web.dto.RosterDtos.RosterSummary;
import jakarta.persistence.EntityManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The write side of the roster: generate, edit one cell, publish.
 *
 * Every write is scoped, audited and optimistic. A cell edit that would create a
 * coverage gap is allowed but reported, because the manager may be mid-fix; an edit
 * that would break a hard rule (leave, assignment, closed process) is rejected.
 */
@Service
public class RosterCommandService {

    private static final Set<String> EDITABLE_STATUSES = Set.of(
            "WORKING", "WEEKLY_OFF");

    /** Statuses owned by another record and never overwritten by a roster edit. */
    private static final Set<String> PROTECTED_DAY_STATUSES = Set.of(
            "LEAVE", "UNAVAILABLE", "COMP_OFF", "PUBLIC_HOLIDAY");

    /** Conflict types that describe a coverage shortfall rather than a broken rule. */
    private static final Set<String> COVERAGE_CONFLICT_TYPES = Set.of(
            "UNCOVERED_SLOT", "UNDER_MIN_HEADCOUNT");

    private final RosterPipelineService pipeline;
    private final RosterQueryService rosterQuery;
    private final ConflictService conflictService;
    private final RosterRepository rosters;
    private final RosterDayRepository rosterDays;
    private final RosterCoverageRepository coverage;
    private final EmployeeRepository employees;
    private final BrandProcessRepository brandProcesses;
    private final MasterDataLookup lookup;
    private final CurrentUserService currentUsers;
    private final ScopeGuard scopeGuard;
    private final EngineInputAssembler assembler;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final EntityManager entityManager;
    private final CoverageService coverageService;
    private final CompOffService compOffService;

    public RosterCommandService(RosterPipelineService pipeline, RosterQueryService rosterQuery,
            ConflictService conflictService, RosterRepository rosters,
            RosterDayRepository rosterDays, RosterCoverageRepository coverage,
            EmployeeRepository employees, BrandProcessRepository brandProcesses,
            MasterDataLookup lookup, CurrentUserService currentUsers, ScopeGuard scopeGuard,
            EngineInputAssembler assembler, JdbcTemplate jdbc, AuditService audit,
            EntityManager entityManager, CoverageService coverageService,
            CompOffService compOffService) {
        this.pipeline = pipeline;
        this.rosterQuery = rosterQuery;
        this.conflictService = conflictService;
        this.rosters = rosters;
        this.rosterDays = rosterDays;
        this.coverage = coverage;
        this.employees = employees;
        this.brandProcesses = brandProcesses;
        this.lookup = lookup;
        this.currentUsers = currentUsers;
        this.scopeGuard = scopeGuard;
        this.assembler = assembler;
        this.jdbc = jdbc;
        this.audit = audit;
        this.entityManager = entityManager;
        this.coverageService = coverageService;
        this.compOffService = compOffService;
    }

    /**
     * Generates and persists a new version.
     *
     * The method is intentionally not one big transaction. A generation is claimed with a
     * row in roster_job whose generated {@code running_key} is unique per month, so a
     * second click or a second instance cannot run the same month concurrently. The claim
     * commits before the engine starts; the roster itself is persisted in its own
     * transaction by {@link RosterPersistenceService}. On failure the job is marked FAILED
     * so the attempt is visible, and a stale RUNNING row is reaped after half an hour.
     */
    public GenerateResult generate(YearMonth month, Long requestedSeed) {
        CurrentUser user = currentUsers.require();
        long seed = requestedSeed != null ? requestedSeed : deterministicSeed(month);
        long jobId = claimJob(month, user.id());
        try {
            PipelineResult result = pipeline.generateAndPersist(month, seed);
            PersistedRoster persisted = result.persisted();
            GenerateResult response = new GenerateResult(
                    persisted.rosterId(),
                    month.toString(),
                    persisted.version(),
                    seed,
                    persisted.dayRows(),
                    persisted.coverageRows(),
                    result.plan().score().total(),
                    result.plan().feasibility().gapLowerBound(),
                    persisted.uncoveredPersonDays());
            finishJob(jobId, "DONE", "version " + persisted.version());
            audit.record("ROSTER_GENERATED", "roster", persisted.rosterId(), Map.of(
                    "month", month.toString(),
                    "version", persisted.version(),
                    "seed", seed,
                    "dayRows", persisted.dayRows(),
                    "coverageRows", persisted.coverageRows(),
                    "score", result.plan().score().total(),
                    "uncovered", persisted.uncoveredPersonDays()));
            return response;
        } catch (DataIntegrityViolationException e) {
            finishJob(jobId, "FAILED", "version conflict");
            throw new ApiException(HttpStatus.CONFLICT,
                    "Another generation for " + month + " finished first; reload and try again");
        } catch (RuntimeException e) {
            finishJob(jobId, "FAILED", e.getClass().getSimpleName());
            throw e;
        }
    }

    /**
     * The default seed is derived from the month and the configuration, so the same
     * master data produces the same roster on every machine and every retry. An explicit
     * seed from a test or a debugging call still wins.
     */
    private long deterministicSeed(YearMonth month) {
        EngineInput preview = assembler.assemble(month, 0L);
        return ConfigHasher.seedFor(ConfigHasher.fingerprint(preview));
    }

    /** Claims the per-month generation lock, reaping a job that died mid-run. */
    private long claimJob(YearMonth month, long userId) {
        jdbc.update("""
                update roster_job
                set status = 'FAILED', finished_at = now(),
                    message = 'Abandoned: the process stopped before finishing'
                where status = 'RUNNING'
                  and roster_month = ?
                  and started_at < (now() - interval 30 minute)
                """, month.toString());
        try {
            KeyHolder keys = new GeneratedKeyHolder();
            jdbc.update(connection -> {
                PreparedStatement statement = connection.prepareStatement("""
                        insert into roster_job (roster_month, status, started_by)
                        values (?, 'RUNNING', ?)
                        """, Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, month.toString());
                statement.setLong(2, userId);
                return statement;
            }, keys);
            Number key = keys.getKey();
            if (key == null) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "Could not start the roster job");
            }
            return key.longValue();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "A generation for " + month + " is already running; wait for it to finish");
        }
    }

    private void finishJob(long jobId, String status, String message) {
        try {
            jdbc.update("""
                    update roster_job
                    set status = ?, finished_at = now(), message = ?
                    where id = ? and status = 'RUNNING'
                    """, status, truncate(message), jobId);
        } catch (RuntimeException e) {
            // The roster result is already committed; do not mask it with bookkeeping.
        }
    }

    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= 500 ? message : message.substring(0, 500);
    }

    @Transactional
    public CellEditResult editCell(YearMonth month, Integer version, CellEditRequest request) {
        CurrentUser user = currentUsers.require();
        Roster roster = rosterQuery.resolve(month, version);
        if (!"DRAFT".equals(roster.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Only draft rosters can be edited; published rosters are immutable");
        }
        if (!YearMonth.from(request.day()).equals(month)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The day " + request.day() + " is not in " + month);
        }

        Employee employee = employees.findById(request.employeeId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Employee " + request.employeeId() + " does not exist"));
        scopeGuard.requireCanEdit(employee);
        if (!employee.isActive()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    employee.getFullName() + " is not an active employee");
        }

        RosterDay existing = rosterDays
                .findByRosterIdAndEmployeeIdAndDay(roster.getId(), employee.getId(), request.day())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "This employee does not have a cell on " + request.day()));

        /*
         * Leave, a block, a comp-off day and a public holiday belong to another record -
         * the leave request, the availability block, the comp-off ledger, the holiday
         * calendar. A roster edit may not quietly overwrite them; it would create a
         * leave clash in the database and hide the real reason the person is away.
         */
        if (PROTECTED_DAY_STATUSES.contains(existing.getStatus())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    employee.getFullName() + " is " + existing.getStatus() + " on "
                            + request.day()
                            + "; edit the leave, availability or comp-off record instead");
        }
        if (Boolean.TRUE.equals(existing.getLocked()) && !user.isAdmin()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This cell is locked after a manual edit; ask an administrator to unlock it");
        }

        String status = request.status().toUpperCase(java.util.Locale.ROOT);
        if (!EDITABLE_STATUSES.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Status must be one of " + EDITABLE_STATUSES);
        }

        MasterDataLookup.Snapshot snapshot = lookup.load(user);
        Long brandProcessId = null;
        Long brandId = null;
        if ("WORKING".equals(status)) {
            if (request.brandProcessId() == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "A working day requires a brandProcessId");
            }
            BrandProcess brandProcess = brandProcesses.findById(request.brandProcessId())
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                            "Brand-process " + request.brandProcessId() + " does not exist"));
            /*
             * Scope is checked on both sides of the edit. An employee in the caller's pod
             * is not enough: the process must also be one the caller can see, otherwise a
             * pod lead could write into another pod's coverage through a shared employee.
             */
            if (!snapshot.visibleBrandProcessIds().contains(brandProcess.getId())) {
                throw new ApiException(HttpStatus.FORBIDDEN,
                        "That brand-process is outside your scope");
            }
            EngineInput input = assembler.assemble(month, roster.getSeed());
            DemandGrid grid = new DemandGrid(input);
            if (grid.required(brandProcess.getId(), request.day()) == 0) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "This brand-process is closed on " + request.day());
            }
            boolean assigned = input.assignments().stream().anyMatch(a ->
                    a.employeeId() == employee.getId()
                            && a.brandProcessId() == brandProcess.getId()
                            && a.activeOn(request.day()));
            if (!assigned) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        employee.getFullName() + " has no active assignment for this process on "
                                + request.day());
            }
            boolean blocked = input.leaves().stream().anyMatch(l ->
                            l.employeeId() == employee.getId() && l.covers(request.day()))
                    || input.blocks().stream().anyMatch(b ->
                            b.employeeId() == employee.getId() && b.covers(request.day()));
            if (blocked) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        employee.getFullName() + " is on approved leave or unavailable on "
                                + request.day());
            }
            brandProcessId = brandProcess.getId();
            brandId = brandProcess.getBrandId();
        } else if (request.brandProcessId() != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "brandProcessId must be null when the status is " + status);
        }

        Long previousBrandProcessId = "WORKING".equals(existing.getStatus())
                ? existing.getBrandProcessId()
                : null;
        Long previousBrandId = "WORKING".equals(existing.getStatus())
                ? existing.getBrandId()
                : null;

        /*
         * Rest is a hard rule. Recompute the employee's run including the proposed cell
         * before writing, so an edit cannot create a seventh consecutive working day even
         * though the edit itself is only one row.
         */
        if ("WORKING".equals(status)) {
            EngineInput input = assembler.assemble(month, roster.getSeed());
            boolean[] working = workingRow(roster.getId(), employee.getId(), month);
            working[request.day().getDayOfMonth() - 1] = true;
            if (RestRules.longestRun(input.carryFor(employee.getId()), working)
                    > RestRules.MAX_CONSECUTIVE_DAYS) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        employee.getFullName() + " would work more than "
                                + RestRules.MAX_CONSECUTIVE_DAYS
                                + " days in a row; move a weekly off first");
            }
        }

        int locked = jdbc.update("""
                update roster
                set row_version = row_version + 1
                where id = ? and row_version = ?
                """, roster.getId(), request.rowVersion());
        if (locked == 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "The roster changed since it was loaded; refresh and try again");
        }

        jdbc.update("""
                update roster_day
                set status = ?, brand_id = ?, brand_process_id = ?, is_manual = true, note = ?,
                    is_relief = false, relief_reason = null,
                    is_locked = true, locked_by = ?, locked_at = now(), lock_reason = 'Manual edit'
                where roster_id = ? and employee_id = ? and day = ?
                """, status, brandId, brandProcessId, request.note(), user.id(),
                roster.getId(), employee.getId(), request.day());

        Set<Long> affectedBrands = new LinkedHashSet<>();
        if (previousBrandId != null) {
            affectedBrands.add(previousBrandId);
        }
        if (brandId != null) {
            affectedBrands.add(brandId);
        }
        if (!affectedBrands.isEmpty()) {
            coverageService.recomputeDay(roster.getId(), request.day(), affectedBrands);
        }

        audit.record("ROSTER_CELL_EDITED", "roster", roster.getId(), Map.of(
                "employeeId", employee.getId(),
                "day", request.day().toString(),
                "from", existing.getStatus(),
                "to", status,
                "brandProcessId", brandProcessId == null ? "none" : brandProcessId));

        List<RosterCoverage> coverageRows = rosterQuery.visibleCoverage(roster.getId(), snapshot);
        CoverageSummary summary = rosterQuery.summarise(coverageRows);

        ConflictReport report = conflictService.report(month, roster.getVersion());
        final Long newBrandProcessId = brandProcessId;
        final Long oldBrandProcessId = previousBrandProcessId;
        List<ConflictDto> relevant = report.conflicts().stream()
                .filter(c -> request.day().equals(c.day())
                        && (employee.getId().equals(c.employeeId())
                                || (newBrandProcessId != null
                                        && newBrandProcessId.equals(c.brandProcessId()))
                                || (oldBrandProcessId != null
                                        && oldBrandProcessId.equals(c.brandProcessId()))))
                .toList();

        return new CellEditResult(
                new CellRow(employee.getId(), request.day(), status, brandProcessId,
                        false, true, request.note()),
                summary,
                request.rowVersion() + 1,
                relevant);
    }

    /** Working days of one employee for the month, indexed by day-of-month - 1. */
    private boolean[] workingRow(long rosterId, long employeeId, YearMonth month) {
        boolean[] working = new boolean[month.lengthOfMonth()];
        for (RosterDay row : rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(rosterId)) {
            if (row.getEmployeeId() != employeeId || !"WORKING".equals(row.getStatus())) {
                continue;
            }
            if (YearMonth.from(row.getDay()).equals(month)) {
                working[row.getDay().getDayOfMonth() - 1] = true;
            }
        }
        return working;
    }

    /**
     * Publishes a draft.
     *
     * Two kinds of blocker are treated differently on purpose. Breaking a hard rule -
     * somebody rostered on approved leave, double-booked, or on a process they are not
     * assigned to - is always refused. A coverage shortfall is a business decision: the
     * demand in the master data can exceed the people available, so an administrator may
     * publish while explicitly accepting the gap. That decision is audited with the count,
     * so it is never silent.
     */
    @Transactional
    public RosterSummary publish(YearMonth month, Integer version, boolean acknowledgeCoverageGaps,
            String reason) {
        CurrentUser user = currentUsers.require();
        Roster roster = rosterQuery.resolve(month, version);
        if (!"DRAFT".equals(roster.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Only a draft roster can be published");
        }

        ConflictReport report = conflictService.report(month, roster.getVersion());
        List<ConflictDto> integrityBlockers = report.conflicts().stream()
                .filter(ConflictDto::blocker)
                .filter(c -> !COVERAGE_CONFLICT_TYPES.contains(c.type()))
                .toList();
        long coverageBlockers = report.conflicts().stream()
                .filter(ConflictDto::blocker)
                .filter(c -> COVERAGE_CONFLICT_TYPES.contains(c.type()))
                .count();

        if (!integrityBlockers.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "The roster breaks " + integrityBlockers.size()
                            + " hard rule(s) - leave, rest, closed days, ISO-week rest or "
                            + "assignment - and cannot be published",
                    report);
        }
        boolean writtenReason = reason != null && !reason.isBlank();
        if (coverageBlockers > 0 && (!acknowledgeCoverageGaps || !writtenReason)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "The roster leaves " + coverageBlockers
                            + " required slot(s) uncovered. Acknowledging the gap requires a "
                            + "written reason before it can be published",
                    report);
        }

        int updated = jdbc.update("""
                update roster
                set status = 'PUBLISHED', published_at = now(), published_by = ?
                where id = ? and status = 'DRAFT'
                """, user.id(), roster.getId());
        if (updated == 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "The roster changed before it could be published");
        }
        jdbc.update("""
                update roster
                set status = 'ARCHIVED'
                where roster_month = ? and id <> ? and status = 'PUBLISHED'
                """, month.toString(), roster.getId());

        int compOffCredits = compOffService.accrueOnPublish(roster.getId());

        audit.record("ROSTER_PUBLISHED", "roster", roster.getId(), Map.of(
                "month", month.toString(),
                "version", roster.getVersion(),
                "acknowledgedCoverageGaps", coverageBlockers,
                "reason", writtenReason ? reason : "none",
                "compOffCredits", compOffCredits));

        /*
         * The status change is issued as SQL so the "where status = 'DRAFT'" guard is
         * atomic. The Roster loaded earlier in this transaction is therefore stale, so the
         * persistence context is cleared before the response is built - otherwise the API
         * would report DRAFT for a roster it just published.
         */
        entityManager.flush();
        entityManager.clear();
        return rosterQuery.toSummary(rosters.findById(roster.getId()).orElseThrow());
    }
}
