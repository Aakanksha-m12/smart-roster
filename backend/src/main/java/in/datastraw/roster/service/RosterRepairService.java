package in.datastraw.roster.service;

import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.AssignmentIndex;
import in.datastraw.roster.engine.AvailabilityIndex;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterGenerator;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.engine.RosterScorer;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.service.RosterPersistenceService.PersistedRoster;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.RosterDtos.ConflictDto;
import in.datastraw.roster.web.dto.RosterDtos.ConflictSummary;
import in.datastraw.roster.web.dto.RosterDtos.CoverageSummary;
import in.datastraw.roster.web.dto.RosterDtos.DiffCell;
import in.datastraw.roster.web.dto.RosterDtos.RepairResult;
import in.datastraw.roster.web.dto.RosterDtos.RosterSummary;
import in.datastraw.roster.web.dto.RosterDtos.VersionDiff;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repairs an existing version instead of throwing the whole month away.
 *
 * A repair starts from the version managers are already following, re-solves it against
 * the current input (a newly approved leave, a block, a holiday or an assignment change)
 * and keeps every cell a manager locked by hand. People whose situation did not change
 * keep their previous cells, so the diff stays small and reviewable; affected people are
 * re-solved completely. The result is always a new draft version that points at the one
 * it repaired, which is what lets the diff view explain the change.
 */
@Service
public class RosterRepairService {

    private static final Set<DayStatus> PROTECTED = Set.of(
            DayStatus.LEAVE, DayStatus.UNAVAILABLE, DayStatus.COMP_OFF, DayStatus.PUBLIC_HOLIDAY);

    private final EngineInputAssembler assembler;
    private final RosterPersistenceService persistence;
    private final RosterRepository rosters;
    private final RosterDayRepository rosterDays;
    private final RosterQueryService rosterQuery;
    private final ConflictService conflictService;
    private final EmployeeRepository employees;
    private final MasterDataLookup lookup;
    private final CurrentUserService currentUsers;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    public RosterRepairService(EngineInputAssembler assembler,
            RosterPersistenceService persistence, RosterRepository rosters,
            RosterDayRepository rosterDays, RosterQueryService rosterQuery,
            ConflictService conflictService, EmployeeRepository employees,
            MasterDataLookup lookup, CurrentUserService currentUsers, AuditService audit,
            JdbcTemplate jdbc) {
        this.assembler = assembler;
        this.persistence = persistence;
        this.rosters = rosters;
        this.rosterDays = rosterDays;
        this.rosterQuery = rosterQuery;
        this.conflictService = conflictService;
        this.employees = employees;
        this.lookup = lookup;
        this.currentUsers = currentUsers;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    /** Repairs a month, defaulting to the latest version and the previous seed. */
    @Transactional
    public RepairResult repair(YearMonth month, Integer fromVersion, String reason) {
        CurrentUser user = currentUsers.require();
        Roster source = rosterFor(month, fromVersion);
        EngineInput input = assembler.assemble(month, source.getSeed());
        DemandGrid grid = new DemandGrid(input);
        AssignmentIndex assignments = new AssignmentIndex(input);
        AvailabilityIndex availability = new AvailabilityIndex(input, grid.days());
        RosterPlan fresh = new RosterGenerator().generate(input);
        RosterScorer scorer = new RosterScorer(input, grid);

        Map<String, RosterDay> sourceByKey = new HashMap<>();
        Set<Long> sourceEmployees = new HashSet<>();
        for (RosterDay row : rosterDays
                .findByRosterIdOrderByEmployeeIdAscDayAsc(source.getId())) {
            sourceByKey.put(key(row.getEmployeeId(), row.getDay()), row);
            sourceEmployees.add(row.getEmployeeId());
        }
        Set<Long> affected = affectedEmployees(fresh, sourceByKey, sourceEmployees);

        List<RosterPlan.Cell> merged = new ArrayList<>(fresh.cells().size());
        for (RosterPlan.Cell candidate : fresh.cells()) {
            RosterDay previous = sourceByKey.get(key(candidate.employeeId(), candidate.day()));
            if (previous != null && Boolean.TRUE.equals(previous.getLocked())) {
                merged.add(toCell(previous));
            } else if (previous != null && !affected.contains(candidate.employeeId())
                    && keepSource(previous, candidate, grid, assignments, availability)) {
                merged.add(toCell(previous));
            } else {
                merged.add(candidate);
            }
        }

        /*
         * Score the merged plan, not the fresh plan. Persisting fresh.score() labelled a
         * roster with the quality of a different solution, which made the dashboard score
         * and the post-repair diff contradict the cells a manager was looking at.
         */
        RosterScorer.Score mergedScore = scorer.scoreCells(merged);
        RosterPlan plan = new RosterPlan(month, merged, mergedScore, fresh.feasibility());
        PersistedRoster persisted = persistence.persist(input, plan, source.getId());
        carryLocks(source.getId(), persisted.rosterId());

        VersionDiff diff = buildDiff(month, source,
                rosters.findById(persisted.rosterId()).orElseThrow());
        audit.record("ROSTER_REPAIRED", "roster", persisted.rosterId(), Map.of(
                "month", month.toString(),
                "fromVersion", source.getVersion(),
                "toVersion", persisted.version(),
                "changedCells", diff.changedCells(),
                "reason", reason == null ? "none" : reason));
        return new RepairResult(
                rosterQuery.toSummary(rosters.findById(persisted.rosterId()).orElseThrow()), diff);
    }

    /**
     * Repairs the published version of a month after a leave decision changed its input.
     * Called after the decision commits, so a repair failure can never lose the approval.
     */
    @Transactional
    public RepairResult repairPublished(YearMonth month, String reason) {
        Roster published = rosters.findByRosterMonthOrderByVersionDesc(month.toString()).stream()
                .filter(r -> "PUBLISHED".equals(r.getStatus()))
                .findFirst()
                .orElse(null);
        if (published == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No published roster for " + month);
        }
        return repair(month, published.getVersion(), reason);
    }

    /** Compares two persisted versions of the same month. */
    @Transactional(readOnly = true)
    public VersionDiff diff(YearMonth month, Integer fromVersion, Integer toVersion) {
        currentUsers.require();
        return buildDiff(month, rosterFor(month, fromVersion), rosterFor(month, toVersion));
    }

    private Roster rosterFor(YearMonth month, Integer version) {
        if (version == null) {
            return rosters.findByRosterMonthOrderByVersionDesc(month.toString()).stream()
                    .findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                            "No roster has been generated for " + month));
        }
        Roster roster = rosters.findByRosterMonthAndVersion(month.toString(), version)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "No version " + version + " for " + month));
        if (!month.toString().equals(roster.getRosterMonth())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Version " + version + " is not a " + month + " roster");
        }
        return roster;
    }

    /**
     * Employees whose input changed. A new leave, block, comp-off or holiday shows up as
     * a protected status in the fresh plan that the previous version did not have, so
     * those people are re-solved instead of being carried over.
     */
    private Set<Long> affectedEmployees(RosterPlan fresh, Map<String, RosterDay> sourceByKey,
            Set<Long> sourceEmployees) {
        Set<Long> affected = new HashSet<>();
        for (RosterPlan.Cell cell : fresh.cells()) {
            if (!sourceEmployees.contains(cell.employeeId())) {
                affected.add(cell.employeeId());
                continue;
            }
            RosterDay previous = sourceByKey.get(key(cell.employeeId(), cell.day()));
            if (previous == null) {
                affected.add(cell.employeeId());
                continue;
            }
            if (PROTECTED.contains(cell.status())
                    && !cell.status().name().equals(previous.getStatus())) {
                affected.add(cell.employeeId());
                continue;
            }
            /*
             * A changed assignment, process calendar or demand level shows up here as a
             * different working process for the same employee-day. The old check only
             * looked at protected statuses, so a brand switching calendars or losing an
             * assignee was repaired with stale cells.
             */
            if (cell.status() == DayStatus.WORKING
                    && "WORKING".equals(previous.getStatus())
                    && !Objects.equals(previous.getBrandProcessId(), cell.brandProcessId())) {
                affected.add(cell.employeeId());
            }
        }
        return affected;
    }

    /**
     * A carried-over cell must still be legal: a working day whose process is now closed,
     * whose owner is now unavailable, or who is no longer assigned falls back to the
     * fresh plan. Non-working days are safe to keep.
     */
    /**
     * A carried-over cell must still be legal AND still describe the same situation as the
     * fresh plan. The previous implementation returned true for every non-working status,
     * so an old CLOSED, IDLE_AVAILABLE or OFF survived even after the day started needing
     * work - a stale status that no validator could explain.
     */
    private boolean keepSource(RosterDay previous, RosterPlan.Cell candidate, DemandGrid grid,
            AssignmentIndex assignments, AvailabilityIndex availability) {
        DayStatus status = status(previous.getStatus());
        if (status == DayStatus.CORRUPT) {
            return false;
        }
        if (status == DayStatus.WORKING) {
            Long brandProcessId = previous.getBrandProcessId();
            if (brandProcessId == null || grid.required(brandProcessId, previous.getDay()) <= 0) {
                return false;
            }
            if (availability.isBlocked(previous.getEmployeeId(), previous.getDay(), grid.days())) {
                return false;
            }
            if (Boolean.TRUE.equals(previous.getRelief())) {
                EngineInput.BrandProcessDef def = grid.brandProcess(brandProcessId);
                return def != null
                        && assignments.eligibleForProcess(previous.getEmployeeId(), def.processId());
            }
            return assignments.assignedTo(previous.getEmployeeId(), brandProcessId, previous.getDay());
        }
        return switch (status) {
            case LEAVE, UNAVAILABLE, COMP_OFF, PUBLIC_HOLIDAY ->
                    candidate.status() == status;
            case WEEKLY_OFF -> candidate.status() == DayStatus.WEEKLY_OFF;
            default -> false;
        };
    }

    /** A repair keeps the manager's locks, so the next repair protects them again. */
    private void carryLocks(long sourceRosterId, long newRosterId) {
        jdbc.update("""
                update roster_day target
                join roster_day source
                  on source.roster_id = ? and source.employee_id = target.employee_id
                 and source.day = target.day
                set target.is_manual = source.is_manual,
                    target.note = source.note,
                    target.is_locked = source.is_locked,
                    target.locked_by = source.locked_by,
                    target.locked_at = source.locked_at,
                    target.lock_reason = source.lock_reason
                where target.roster_id = ? and source.is_locked = true
                """, sourceRosterId, newRosterId);
    }

    private VersionDiff buildDiff(YearMonth month, Roster before, Roster after) {
        /*
         * A pod lead may compare versions, but only the part of the company they can see.
         * Filtering the cells alone is not enough: the coverage totals and the change count
         * would still reveal another pod's workload, so both are recomputed from the same
         * scoped snapshot.
         */
        MasterDataLookup.Snapshot snapshot = lookup.load(currentUsers.require());

        List<RosterDay> beforeRows =
                rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(before.getId());
        List<RosterDay> afterRows =
                rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(after.getId());
        Map<String, RosterDay> beforeByKey = index(beforeRows);
        Map<String, RosterDay> afterByKey = index(afterRows);
        Map<Long, String> names = new HashMap<>();
        for (Employee employee : employees.findAllByOrderByIdAsc()) {
            names.put(employee.getId(), employee.getFullName());
        }

        Set<String> keys = new LinkedHashSet<>(beforeByKey.keySet());
        keys.addAll(afterByKey.keySet());
        List<DiffCell> changes = new ArrayList<>();
        for (String key : keys) {
            RosterDay old = beforeByKey.get(key);
            RosterDay now = afterByKey.get(key);
            if (now != null && old != null && !differs(old, now)) {
                continue;
            }
            long employeeId = now != null ? now.getEmployeeId() : old.getEmployeeId();
            if (!snapshot.visibleEmployeeIds().contains(employeeId)) {
                continue;
            }
            LocalDate day = now != null ? now.getDay() : old.getDay();
            String change;
            if (old == null) {
                change = "ADDED";
            } else if (now == null) {
                change = "REMOVED";
            } else if (!Objects.equals(old.getStatus(), now.getStatus())) {
                change = "STATUS_CHANGED";
            } else {
                change = "PROCESS_CHANGED";
            }
            changes.add(new DiffCell(
                    employeeId,
                    names.get(employeeId),
                    day,
                    old == null ? null : old.getStatus(),
                    now == null ? null : now.getStatus(),
                    old == null ? null : old.getBrandProcessId(),
                    now == null ? null : now.getBrandProcessId(),
                    change));
        }
        changes.sort(Comparator.comparing(DiffCell::day)
                .thenComparing(DiffCell::employeeId));

        CoverageSummary beforeCoverage =
                rosterQuery.summarise(rosterQuery.visibleCoverage(before.getId(), snapshot));
        CoverageSummary afterCoverage =
                rosterQuery.summarise(rosterQuery.visibleCoverage(after.getId(), snapshot));
        List<ConflictDto> afterConflicts =
                conflictService.report(month, after.getVersion()).conflicts();
        ConflictSummary conflictSummary = summarise(afterConflicts);

        List<String> summary = new ArrayList<>();
        summary.add("v" + before.getVersion() + " -> v" + after.getVersion() + ": "
                + changes.size() + " cell(s) changed");
        summary.add("Coverage: " + beforeCoverage.covered() + "/" + beforeCoverage.required()
                + " -> " + afterCoverage.covered() + "/" + afterCoverage.required()
                + " (" + afterCoverage.deficit() + " slot(s) still uncovered)");
        summary.add("After repair: " + conflictSummary.blockers() + " blocker(s), "
                + conflictSummary.high() + " high, " + conflictSummary.medium() + " medium");

        return new VersionDiff(
                before.getId(), before.getVersion(),
                after.getId(), after.getVersion(),
                beforeCoverage, afterCoverage,
                changes.size(), List.copyOf(changes), List.copyOf(summary), conflictSummary);
    }

    private static boolean differs(RosterDay old, RosterDay now) {
        return !Objects.equals(old.getStatus(), now.getStatus())
                || !Objects.equals(old.getBrandProcessId(), now.getBrandProcessId())
                || !Objects.equals(old.getRelief(), now.getRelief());
    }

    private static Map<String, RosterDay> index(List<RosterDay> rows) {
        Map<String, RosterDay> out = new HashMap<>();
        for (RosterDay row : rows) {
            out.put(key(row.getEmployeeId(), row.getDay()), row);
        }
        return out;
    }

    private static ConflictSummary summarise(List<ConflictDto> conflicts) {
        int blockers = 0;
        int high = 0;
        int medium = 0;
        int low = 0;
        for (ConflictDto conflict : conflicts) {
            switch (conflict.severity()) {
                case "BLOCKER" -> blockers++;
                case "HIGH" -> high++;
                case "MEDIUM" -> medium++;
                default -> low++;
            }
        }
        return new ConflictSummary(conflicts.size(), blockers, high, medium, low);
    }

    private static String key(long employeeId, LocalDate day) {
        return employeeId + "|" + day;
    }

    private static RosterPlan.Cell toCell(RosterDay row) {
        DayStatus status = status(row.getStatus());
        return new RosterPlan.Cell(
                row.getEmployeeId(),
                row.getDay(),
                status == DayStatus.WORKING ? row.getBrandProcessId() : null,
                status,
                Boolean.TRUE.equals(row.getRelief()));
    }

    private static DayStatus status(String value) {
        if (value == null) {
            return DayStatus.CORRUPT;
        }
        return switch (value) {
            case "WORKING" -> DayStatus.WORKING;
            case "WEEKLY_OFF" -> DayStatus.WEEKLY_OFF;
            case "LEAVE" -> DayStatus.LEAVE;
            case "UNAVAILABLE" -> DayStatus.UNAVAILABLE;
            case "PUBLIC_HOLIDAY" -> DayStatus.PUBLIC_HOLIDAY;
            case "COMP_OFF" -> DayStatus.COMP_OFF;
            case "CLOSED", "NOT_SCHEDULED" -> DayStatus.CLOSED;
            case "IDLE_AVAILABLE" -> DayStatus.IDLE_AVAILABLE;
            default -> DayStatus.CORRUPT;
        };
    }
}
