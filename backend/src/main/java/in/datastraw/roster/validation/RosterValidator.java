package in.datastraw.roster.validation;

import in.datastraw.roster.engine.AssignmentIndex;
import in.datastraw.roster.engine.AvailabilityIndex;
import in.datastraw.roster.engine.CoverageCounter;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.FeasibilityChecker;
import in.datastraw.roster.engine.OffPolicy;
import in.datastraw.roster.engine.RestRules;
import in.datastraw.roster.engine.RosterPlan;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * Coverage, rest, availability and off entitlement all come from the shared engine
 * classes rather than being re-implemented here. That is deliberate: the old validator
 * counted coverage by stored process while the generator counted brand-days, so the two
 * disagreed after every manual edit.
 *
 * A weekly off is only a day whose status is WEEKLY_OFF. A regular closed weekday is
 * CLOSED and credits rest; a public holiday and leave break a run but never credit it.
 */
public final class RosterValidator {

    private final EngineInput input;
    private final DemandGrid grid;
    private final FeasibilityChecker checker;
    private final AssignmentIndex assignments;
    private final AvailabilityIndex availability;
    private final OffPolicy policy;
    private final SuggestionService suggestions = new SuggestionService();
    private final Map<Long, EngineInput.EmployeeDef> employeesById = new HashMap<>();

    public RosterValidator(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.checker = new FeasibilityChecker(input, grid);
        this.assignments = new AssignmentIndex(input);
        this.availability = new AvailabilityIndex(input, grid.days());
        this.policy = new OffPolicy(input, grid);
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
        Set<String> seenWorking = new HashSet<>();
        Map<Long, Map<LocalDate, RosterPlan.Cell>> byEmployee = new HashMap<>();

        for (RosterPlan.Cell cell : cells) {
            byEmployee.computeIfAbsent(cell.employeeId(), k -> new HashMap<>())
                    .put(cell.day(), cell);
        }

        Map<Long, Map<LocalDate, Integer>> covered = CoverageCounter.count(input, grid, cells);

        for (RosterPlan.Cell cell : cells) {
            if (!employeesById.containsKey(cell.employeeId())) {
                conflicts.add(Conflict.of(ConflictType.UNKNOWN_EMPLOYEE, cell.day(),
                        cell.employeeId(), cell.brandProcessId(), 1,
                        "Employee " + cell.employeeId() + " is not in master data but appears on "
                                + cell.day(),
                        "Remove the stale row or restore the employee"));
                continue;
            }
            if (cell.status() == DayStatus.CORRUPT) {
                conflicts.add(Conflict.of(ConflictType.CORRUPT_DAY_STATUS, cell.day(),
                        cell.employeeId(), null, 1,
                        name(cell.employeeId()) + " has an unrecognised status on " + cell.day(),
                        "Fix the roster_day row or regenerate the roster"));
                continue;
            }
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

            if (isBlocked(cell.employeeId(), cell.day())) {
                conflicts.add(Conflict.of(ConflictType.LEAVE_CLASH, cell.day(), cell.employeeId(),
                        cell.brandProcessId(), 1,
                        name(cell.employeeId()) + " is on leave or unavailable on " + cell.day(),
                        "Remove this shift or reassign it to a qualified backup"));
            }
            if (!cell.relief() && !canServe(cell.employeeId(), cell.brandProcessId(), cell.day())) {
                conflicts.add(Conflict.of(ConflictType.UNAUTHORISED_BRAND_PROCESS, cell.day(),
                        cell.employeeId(), cell.brandProcessId(), 1,
                        name(cell.employeeId()) + " has no assignment for "
                                + label(cell.brandProcessId()) + " on " + cell.day(),
                        "Assign the employee to this process or pick somebody who is assigned"));
            }
            /*
             * Relief is a real authorisation claim, not an exemption from validation. The
             * old check skipped this branch when relief was true, so an unqualified person
             * (or a SHADOW-only observer) could be flagged as cover and publish.
             */
            if (cell.relief() && !canRelieve(cell.employeeId(), cell.brandProcessId(), cell.day())) {
                conflicts.add(Conflict.of(ConflictType.UNAUTHORISED_BRAND_PROCESS, cell.day(),
                        cell.employeeId(), cell.brandProcessId(), 1,
                        name(cell.employeeId()) + " is marked as relief for "
                                + label(cell.brandProcessId()) + " on " + cell.day()
                                + " but is not PRIMARY/TRAINED for that process",
                        "Pick an assigned owner or a PRIMARY/TRAINED backup"));
            }
            if (grid.required(cell.brandProcessId(), cell.day()) == 0) {
                conflicts.add(Conflict.of(ConflictType.WORKING_ON_CLOSED_DAY, cell.day(),
                        cell.employeeId(), cell.brandProcessId(), 1,
                        name(cell.employeeId()) + " is rostered on " + label(cell.brandProcessId())
                                + " on " + cell.day() + ", which is closed or a public holiday",
                        "Move the shift to an open day or mark the day as holiday work"));
            }
        }

        missingCells(byEmployee, conflicts);
        coverageConflicts(cells, covered, conflicts);
        employeeConflicts(byEmployee, conflicts);
        offCapConflicts(cells, conflicts);
        contentionConflicts(cells, covered, conflicts);
        return List.copyOf(conflicts);
    }

    /** Every active employee should have one explainable cell per day. */
    private void missingCells(Map<Long, Map<LocalDate, RosterPlan.Cell>> byEmployee,
            List<Conflict> conflicts) {
        for (EngineInput.EmployeeDef employee : input.employees()) {
            Map<LocalDate, RosterPlan.Cell> cells = byEmployee.getOrDefault(employee.id(), Map.of());
            for (LocalDate day : grid.days()) {
                if (!cells.containsKey(day)) {
                    conflicts.add(Conflict.of(ConflictType.MISSING_CELL, day, employee.id(), null, 1,
                            employee.name() + " has no cell on " + day,
                            "Regenerate the roster or add the missing employee-day cell"));
                }
            }
        }
    }

    private void coverageConflicts(List<RosterPlan.Cell> cells,
            Map<Long, Map<LocalDate, Integer>> covered, List<Conflict> conflicts) {
        Map<String, FeasibilityChecker.ProcessGap> gaps = new HashMap<>();
        for (FeasibilityChecker.ProcessGap gap : checker.check().processGaps()) {
            gaps.put(gap.brandProcessId() + "|" + gap.day(), gap);
        }
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            for (LocalDate day : grid.days()) {
                int required = grid.required(bp.id(), day);
                if (required == 0) {
                    continue;
                }
                int have = CoverageCounter.covered(covered, bp.id(), day);
                if (have >= required) {
                    continue;
                }
                ConflictType type = have == 0
                        ? ConflictType.UNCOVERED_SLOT
                        : ConflictType.UNDER_MIN_HEADCOUNT;
                FeasibilityChecker.ProcessGap gap = gaps.get(bp.id() + "|" + day);
                String cause = gap == null ? null : gap.reason();
                String backup = suggestions.suggest(input, grid, cells, covered, bp.id(), day,
                        required, have).orElse(null);
                String message = label(bp.id()) + " needs " + required + " on " + day
                        + " but has " + have + (cause == null ? "" : "; " + cause);
                conflicts.add(Conflict.of(type, day, null, bp.id(), required - have, message,
                        backup == null
                                ? "No qualified backup is free; add a trained person or accept the gap"
                                : "Cover with " + backup));
            }
        }
    }

    private void employeeConflicts(Map<Long, Map<LocalDate, RosterPlan.Cell>> byEmployee,
            List<Conflict> conflicts) {
        for (EngineInput.EmployeeDef employee : input.employees()) {
            Map<LocalDate, RosterPlan.Cell> cells = byEmployee.getOrDefault(employee.id(), Map.of());
            int carry = input.carryFor(employee.id());
            boolean[] working = new boolean[grid.days().size()];
            boolean[] schedulable = policy.schedulable(employee, availability);
            int offs = 0;
            int missed = 0;
            int fixedMissed = 0;
            Map<String, Integer> offsByWeek = new HashMap<>();
            for (int d = 0; d < grid.days().size(); d++) {
                LocalDate day = grid.days().get(d);
                RosterPlan.Cell cell = cells.get(day);
                working[d] = cell != null && cell.status() == DayStatus.WORKING;
                if (cell != null && cell.status() == DayStatus.WEEKLY_OFF && !isBlocked(employee.id(), day)) {
                    offs++;
                    offsByWeek.merge(RestRules.isoWeekKey(day), 1, Integer::sum);
                    if (policy.countsPreferenceMiss(employee, day)) {
                        missed++;
                    }
                }
            }

            /*
             * A FIXED weekday requires an off on every occurrence the person could
             * actually work. Extra offs elsewhere are not a violation - a person with two
             * weekly offs still gets their fixed Saturday and one flexible day. Counting
             * every non-preferred off as a miss made a perfectly legal roster unpublishable.
             */
            if (policy.isFixed(employee)) {
                for (int d = 0; d < grid.days().size(); d++) {
                    LocalDate day = grid.days().get(d);
                    if (!schedulable[d] || !policy.isPreferred(employee, day)) {
                        continue;
                    }
                    RosterPlan.Cell cell = cells.get(day);
                    if (cell == null || cell.status() != DayStatus.WEEKLY_OFF) {
                        fixedMissed++;
                    }
                }
            }

            int longest = RestRules.longestRun(carry, working);
            if (longest > RestRules.MAX_CONSECUTIVE_DAYS) {
                conflicts.add(Conflict.of(ConflictType.CONSECUTIVE_DAYS, null, employee.id(), null,
                        longest,
                        employee.name() + " works " + longest + " days in a row; the limit is "
                                + RestRules.MAX_CONSECUTIVE_DAYS,
                        "Move a weekly off into that stretch"));
            }

            if (employee.rule() == EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK) {
                for (OffPolicy.WeekRequirement week
                        : policy.requirements(employee, availability, offsByWeek)) {
                    if (week.missing() > 0) {
                        conflicts.add(Conflict.of(ConflictType.ISO_WEEK_OFF_MISSING, null,
                                employee.id(), null, week.missing(),
                                employee.name() + " has " + week.credited() + " rest day(s) in ISO week "
                                        + week.isoWeek() + "; the rule requires " + week.required(),
                                "Add a weekly off in ISO week " + week.isoWeek()));
                    }
                }
            }

            if (missed > 0) {
                conflicts.add(Conflict.of(ConflictType.OFF_PREFERENCE_MISS, null, employee.id(), null,
                        missed,
                        employee.name() + " has " + missed + " off day(s) outside their preferred "
                                + employee.preferredOffDays(),
                        "Shift these offs onto the preferred weekday where coverage allows"));
            }
            if (fixedMissed > 0) {
                conflicts.add(new Conflict(ConflictType.OFF_PREFERENCE_MISS, Severity.BLOCKER, null,
                        employee.id(), null, fixedMissed,
                        employee.name() + " is missing " + fixedMissed + " fixed off day(s) on "
                                + employee.preferredOffDays(),
                        "Restore the fixed day or change the preference to PREFERRED"));
            }
        }
    }

    private void offCapConflicts(List<RosterPlan.Cell> cells, List<Conflict> conflicts) {
        int[] byDay = new int[grid.days().size()];
        Map<Long, Map<Integer, Integer>> byPod = new HashMap<>();
        Map<Long, Integer> podSize = new HashMap<>();
        for (EngineInput.EmployeeDef employee : input.employees()) {
            podSize.merge(employee.podId(), 1, Integer::sum);
        }
        for (RosterPlan.Cell cell : cells) {
            if (cell.status() != DayStatus.WEEKLY_OFF) {
                continue;
            }
            int d = grid.days().indexOf(cell.day());
            if (d < 0 || isBlocked(cell.employeeId(), cell.day())) {
                continue;
            }
            byDay[d]++;
            EngineInput.EmployeeDef employee = employeesById.get(cell.employeeId());
            if (employee != null) {
                byPod.computeIfAbsent(employee.podId(), k -> new HashMap<>())
                        .merge(d, 1, Integer::sum);
            }
        }
        for (int d = 0; d < byDay.length; d++) {
            int companyLimit = input.offCaps().companyLimit(
                    input.employees().size(), grid.days().get(d).getDayOfWeek());
            if (byDay[d] > companyLimit) {
                conflicts.add(Conflict.of(ConflictType.OFF_CAP_EXCEEDED, grid.days().get(d), null,
                        null, byDay[d] - companyLimit,
                        byDay[d] + " people are on a weekly off on " + grid.days().get(d)
                                + "; the company cap is " + companyLimit
                                + (grid.days().get(d).getDayOfWeek().getValue() >= 6
                                        ? " (weekend cap)" : ""),
                        "Stagger the offs or record why the cap cannot be met"));
            }
        }
        for (Map.Entry<Long, Map<Integer, Integer>> pod : byPod.entrySet()) {
            for (Map.Entry<Integer, Integer> day : pod.getValue().entrySet()) {
                int limit = input.offCaps().podLimit(
                        podSize.getOrDefault(pod.getKey(), 1),
                        grid.days().get(day.getKey()).getDayOfWeek());
                if (day.getValue() > limit) {
                    conflicts.add(Conflict.of(ConflictType.OFF_CAP_EXCEEDED,
                            grid.days().get(day.getKey()), null, null,
                            day.getValue() - limit,
                            "Pod " + pod.getKey() + " has " + day.getValue()
                                    + " people off on " + grid.days().get(day.getKey())
                                    + "; the pod cap is " + limit,
                            "Stagger the offs or record why the cap cannot be met"));
                }
            }
        }
    }

    /**
     * Names the person, the day and both brands when somebody the roster is counting on
     * is already working elsewhere. This is the honest replacement for a DOUBLE_BOOKED
     * check that can never fire on persisted rows.
     */
    private void contentionConflicts(List<RosterPlan.Cell> cells,
            Map<Long, Map<LocalDate, Integer>> covered, List<Conflict> conflicts) {
        Map<LocalDate, Map<Long, Long>> workedBrand = new HashMap<>();
        for (RosterPlan.Cell cell : cells) {
            if (cell.status() == DayStatus.WORKING) {
                workedBrand.computeIfAbsent(cell.day(), k -> new HashMap<>())
                        .put(cell.employeeId(), grid.brandOf(cell.brandProcessId()));
            }
        }
        Set<String> emitted = new HashSet<>();
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            for (LocalDate day : grid.days()) {
                int required = grid.required(bp.id(), day);
                if (required == 0 || CoverageCounter.covered(covered, bp.id(), day) >= required) {
                    continue;
                }
                for (EngineInput.EmployeeDef employee : input.employees()) {
                    Long workingBrand = workedBrand.getOrDefault(day, Map.of()).get(employee.id());
                    if (workingBrand == null || workingBrand == bp.brandId()) {
                        continue;
                    }
                    boolean qualified = assignments.assignedTo(employee.id(), bp.id(), day)
                            || assignments.eligibleForProcess(employee.id(), bp.processId());
                    if (!qualified || isBlocked(employee.id(), day)) {
                        continue;
                    }
                    String key = employee.id() + "|" + day + "|" + bp.id();
                    if (emitted.add(key)) {
                        conflicts.add(Conflict.of(ConflictType.RESOURCE_CONTENTION, day,
                                employee.id(), bp.id(), 1,
                                employee.name() + " is working brand " + workingBrand + " but "
                                        + label(bp.id()) + " also needs them on " + day,
                                "Move the shift to another qualified person or accept the gap"));
                    }
                    break;
                }
            }
        }
    }

    private String name(long employeeId) {
        EngineInput.EmployeeDef employee = employeesById.get(employeeId);
        return employee == null ? "Employee " + employeeId : employee.name();
    }

    /** Human label using the brand and process names, never the raw join id. */
    private String label(long brandProcessId) {
        EngineInput.BrandProcessDef bp = grid.brandProcess(brandProcessId);
        if (bp != null) {
            return bp.label();
        }
        Long brandId = grid.brandOf(brandProcessId);
        return "brand " + (brandId == null ? "?" : brandId) + " / process ?";
    }

    private boolean isBlocked(long employeeId, LocalDate day) {
        return availability.isBlocked(employeeId, day, grid.days());
    }

    private boolean canServe(long employeeId, long brandProcessId, LocalDate day) {
        return assignments.assignedTo(employeeId, brandProcessId, day);
    }

    /**
     * Relief must match the exact process and be open. Assigned owners are allowed through
     * the normal branch; this branch is for a qualified backup covering a process they do
     * not own. SHADOW-only links deliberately fail.
     */
    private boolean canRelieve(long employeeId, long brandProcessId, LocalDate day) {
        Long brandId = grid.brandOf(brandProcessId);
        if (brandId == null) {
            return false;
        }
        return assignments.openCoverableProcesses(employeeId, brandId, day, grid)
                .contains(brandProcessId);
    }
}
