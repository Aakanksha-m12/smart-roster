package in.datastraw.roster.validation;

import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.FeasibilityChecker;
import in.datastraw.roster.engine.RosterPlan;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Section D of the brief: detect conflicts in a generated roster and say what to do
 * about them.
 *
 * The validator re-derives everything from the plan instead of trusting the generator,
 * so it also catches rosters that were edited by hand or loaded from the database.
 *
 * Coverage is credited per brand-day: a WORKING cell covers every open process of the
 * brand the employee is assigned to, not just the process stored in the cell. That is
 * the same rule the generator and the scorer use, so the three can never disagree.
 *
 * A weekly off is only a day whose status is WEEKLY_OFF. A closed client calendar
 * (NOT_SCHEDULED), a public holiday or a leave day is not an off, which is what stops
 * Mon-Sat staff from being reported as taking five offs a month when they take three.
 */
public final class RosterValidator {

    private final EngineInput input;
    private final DemandGrid grid;
    private final FeasibilityChecker checker;
    private final SuggestionService suggestions = new SuggestionService();
    private final Map<Long, EngineInput.EmployeeDef> employeesById = new HashMap<>();

    public RosterValidator(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.checker = new FeasibilityChecker(input, grid);
        for (EngineInput.EmployeeDef employee : input.employees()) {
            employeesById.put(employee.id(), employee);
        }
    }

    public List<Conflict> validate(RosterPlan plan) {
        return validate(plan.cells());
    }

    /**
     * Validate cells loaded from the database, where there is no in-memory RosterPlan.
     * The rules are identical; only the source of the cells changes.
     */
    public List<Conflict> validate(List<RosterPlan.Cell> cells) {
        List<Conflict> conflicts = new ArrayList<>();
        Map<Long, Map<LocalDate, Integer>> covered = new HashMap<>();
        Set<String> seenWorking = new HashSet<>();
        Map<Long, Map<LocalDate, RosterPlan.Cell>> byEmployee = new HashMap<>();

        for (RosterPlan.Cell cell : cells) {
            byEmployee.computeIfAbsent(cell.employeeId(), k -> new HashMap<>())
                    .put(cell.day(), cell);
            if (cell.off()) {
                continue;
            }
            String key = cell.employeeId() + "|" + cell.day();
            if (!seenWorking.add(key)) {
                conflicts.add(Conflict.of(ConflictType.DOUBLE_BOOKED, cell.day(), cell.employeeId(),
                        cell.brandProcessId(), 1,
                        name(cell.employeeId()) + " appears twice on " + cell.day(), null));
                continue;
            }
            Long brandId = grid.brandOf(cell.brandProcessId());
            if (brandId != null) {
                for (long bp : grid.openAssignedProcesses(cell.employeeId(), brandId, cell.day())) {
                    covered.computeIfAbsent(bp, k -> new HashMap<>())
                            .merge(cell.day(), 1, Integer::sum);
                }
            }

            if (isBlocked(cell.employeeId(), cell.day())) {
                conflicts.add(Conflict.of(ConflictType.LEAVE_CLASH, cell.day(), cell.employeeId(),
                        cell.brandProcessId(), 1,
                        name(cell.employeeId()) + " is on leave or blocked on " + cell.day(),
                        "Remove this shift or reassign it to a backup"));
            } else if (!canServe(cell.employeeId(), cell.brandProcessId(), cell.day())) {
                conflicts.add(Conflict.of(ConflictType.UNAUTHORISED_BRAND_PROCESS, cell.day(),
                        cell.employeeId(), cell.brandProcessId(), 1,
                        name(cell.employeeId()) + " has no assignment for brand-process "
                                + cell.brandProcessId() + " on " + cell.day(),
                        "Assign the employee to this process or pick somebody who is assigned"));
            }
        }

        coverageConflicts(cells, covered, conflicts);
        employeeConflicts(byEmployee, conflicts);
        return List.copyOf(conflicts);
    }

    private void coverageConflicts(List<RosterPlan.Cell> cells,
            Map<Long, Map<LocalDate, Integer>> covered, List<Conflict> conflicts) {
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            Map<LocalDate, Integer> perDay = covered.getOrDefault(bp.id(), Map.of());
            for (LocalDate day : grid.days()) {
                int required = grid.required(bp.id(), day);
                if (required == 0) {
                    continue;
                }
                int have = perDay.getOrDefault(day, 0);
                if (have >= required) {
                    continue;
                }
                ConflictType type = have == 0
                        ? ConflictType.UNCOVERED_SLOT
                        : ConflictType.UNDER_MIN_HEADCOUNT;
                String backup = suggestions.suggest(input, cells, bp.id(), day).orElse(null);
                conflicts.add(Conflict.of(type, day, null, bp.id(), required - have,
                        "Brand-process " + bp.id() + " needs " + required + " on " + day
                                + " but has " + have,
                        backup == null ? "No backup has an active assignment for this process"
                                : "Cover with " + backup));
            }
        }
    }

    private void employeeConflicts(Map<Long, Map<LocalDate, RosterPlan.Cell>> byEmployee,
            List<Conflict> conflicts) {
        for (EngineInput.EmployeeDef employee : input.employees()) {
            Map<LocalDate, RosterPlan.Cell> cells = byEmployee.getOrDefault(employee.id(), Map.of());
            int run = 0;
            int longest = 0;
            int offs = 0;
            int missed = 0;
            for (LocalDate day : grid.days()) {
                RosterPlan.Cell cell = cells.get(day);
                boolean working = cell != null && cell.status() == in.datastraw.roster.engine.DayStatus.WORKING;
                if (working) {
                    run++;
                    longest = Math.max(longest, run);
                } else {
                    run = 0;
                    if (cell != null
                            && cell.status() == in.datastraw.roster.engine.DayStatus.WEEKLY_OFF
                            && !isBlocked(employee.id(), day)) {
                        offs++;
                        if (!employee.preferredOffDays().isEmpty()
                                && !employee.preferredOffDays().contains(day.getDayOfWeek())) {
                            missed++;
                        }
                    }
                }
            }

            if (longest > 6) {
                conflicts.add(Conflict.of(ConflictType.CONSECUTIVE_DAYS, null, employee.id(), null,
                        longest,
                        employee.name() + " works " + longest + " days in a row",
                        "Move a weekly off into that stretch"));
            }

            int target = checker.forcedOffs(employee, grid.days());
            if (offs != target) {
                conflicts.add(Conflict.of(ConflictType.OFF_COUNT_MISMATCH, null, employee.id(), null,
                        Math.abs(offs - target),
                        employee.name() + " has " + offs + " weekly offs, rule requires " + target,
                        "Add or remove " + Math.abs(offs - target) + " off day(s)"));
            }

            if (missed > 0 && !employee.preferredOffDays().isEmpty()) {
                conflicts.add(Conflict.of(ConflictType.OFF_PREFERENCE_MISS, null, employee.id(), null,
                        missed,
                        employee.name() + " has " + missed + " off day(s) outside their preference",
                        "Shift these offs onto the preferred weekday where coverage allows"));
            }
        }
    }

    private String name(long employeeId) {
        EngineInput.EmployeeDef employee = employeesById.get(employeeId);
        return employee == null ? "Employee " + employeeId : employee.name();
    }

    private boolean isBlocked(long employeeId, LocalDate day) {
        return input.leaves().stream()
                        .anyMatch(l -> l.employeeId() == employeeId && l.covers(day))
                || input.blocks().stream()
                        .anyMatch(b -> b.employeeId() == employeeId && b.covers(day));
    }

    private boolean canServe(long employeeId, long brandProcessId, LocalDate day) {
        return input.assignments().stream().anyMatch(a -> a.employeeId() == employeeId
                && a.brandProcessId() == brandProcessId
                && a.activeOn(day));
    }
}
