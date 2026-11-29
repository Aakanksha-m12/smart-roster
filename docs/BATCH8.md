# Batch 8 - persistence and real-data generation

Every file below is already on disk under `C:\dev\roster-app` and has been compiled and tested.
The full build is 18 unit tests plus 9 integration tests, all green on MySQL 8.4.

Run from `C:\dev\roster-app\backend`:

```powershell
.\mvnw.cmd -B -o test                 # 18 unit tests, no Docker
.\mvnw.cmd -B -o clean verify         # 18 + 9 integration tests, needs Docker
```

## `backend/src/main/java/in/datastraw/roster/engine/DayStatus.java`

```java
package in.datastraw.roster.engine;

/**
 * Why an employee is or is not working on a given day.
 *
 * Mirrors the roster_day.status enum in the schema, minus PUBLIC_HOLIDAY and COMP_OFF,
 * which are applied when a plan is persisted rather than decided by the scheduler.
 * A non-working day must always be explainable: an unexplained absence is exactly the
 * kind of thing that makes a roster impossible to defend in a review.
 */
public enum DayStatus {

    /** The employee serves the brand-process in the same cell. */
    WORKING,

    /** The employee's weekly rest day. */
    WEEKLY_OFF,

    /** Approved leave. */
    LEAVE,

    /** An availability block: training, travel, anything not leave. */
    UNAVAILABLE
}
```

## `backend/src/main/java/in/datastraw/roster/engine/RosterPlan.java`

```java
package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * The engine's output: one cell per employee per day.
 *
 * A cell carries the brand-PROCESS the employee served, because demand is keyed on
 * brand_process (one brand can run several processes with different calendars and
 * minimum headcounts), plus the status that explains a non-working day. The invariant
 * enforced below is the same one the database check constraint ck_rd_brand applies:
 * a brand is present exactly when the status is WORKING.
 */
public record RosterPlan(
        YearMonth month,
        List<Cell> cells,
        RosterScorer.Score score,
        FeasibilityChecker.Result feasibility) {

    public RosterPlan {
        cells = List.copyOf(cells);
    }

    public record Cell(long employeeId, LocalDate day, Long brandProcessId, DayStatus status) {

        public Cell {
            if (status == null) {
                throw new IllegalArgumentException("status is required");
            }
            if ((status == DayStatus.WORKING) != (brandProcessId != null)) {
                throw new IllegalArgumentException(
                        "WORKING requires a brand-process, and only WORKING may carry one: employee "
                                + employeeId + " on " + day + " is " + status);
            }
        }

        public boolean off() {
            return status != DayStatus.WORKING;
        }
    }

    public long offDays(long employeeId) {
        return cells.stream().filter(c -> c.employeeId() == employeeId && c.off()).count();
    }

    public long daysWith(DayStatus status) {
        return cells.stream().filter(c -> c.status() == status).count();
    }
}
```

## `backend/src/main/java/in/datastraw/roster/engine/RosterState.java`

```java
package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mutable working copy of one month.
 *
 * Three independent facts per employee-day, which is why they are three arrays:
 *
 *   brandProcess[e][d] - the brand-process served that day, or 0 when none yet
 *   weeklyOff[e][d]    - the weekly rest day chosen by OffPlacer
 *   blocked[e][d]      - approved leave or an availability block
 *
 * "Off" and "not yet assigned" must never collapse into the same value: if they do,
 * the assigner happily fills a day that was just marked as somebody's weekly off.
 * Leave also does not count as a weekly off, so a roster cannot spend leave as rest.
 */
public final class RosterState {

    private final EngineInput input;
    private final List<EngineInput.EmployeeDef> employees;
    private final List<LocalDate> days;
    private final Map<Long, List<EngineInput.AssignmentDef>> assignmentsByEmployee;
    private final long[][] brandProcess;
    private final boolean[][] weeklyOff;
    private final boolean[][] blocked;
    private final boolean[][] onLeave;

    private RosterState(EngineInput input, List<LocalDate> days) {
        this.input = input;
        this.employees = List.copyOf(input.employees());
        this.days = List.copyOf(days);
        this.assignmentsByEmployee = new HashMap<>();
        for (EngineInput.AssignmentDef a : input.assignments()) {
            assignmentsByEmployee.computeIfAbsent(a.employeeId(), k -> new ArrayList<>()).add(a);
        }
        this.brandProcess = new long[employees.size()][days.size()];
        this.weeklyOff = new boolean[employees.size()][days.size()];
        this.blocked = new boolean[employees.size()][days.size()];
        this.onLeave = new boolean[employees.size()][days.size()];
    }

    public static RosterState create(EngineInput input, DemandGrid grid) {
        RosterState state = new RosterState(input, grid.days());
        state.markBlocked();
        return state;
    }

    private void markBlocked() {
        for (int e = 0; e < employees.size(); e++) {
            long employeeId = employees.get(e).id();
            for (int d = 0; d < days.size(); d++) {
                LocalDate day = days.get(d);
                boolean onLeave = input.leaves().stream()
                        .anyMatch(l -> l.employeeId() == employeeId && l.covers(day));
                boolean unavailable = input.blocks().stream()
                        .anyMatch(b -> b.employeeId() == employeeId && b.covers(day));
                blocked[e][d] = onLeave || unavailable;
                this.onLeave[e][d] = onLeave;
            }
        }
    }

    public int employeeCount() {
        return employees.size();
    }

    public int dayCount() {
        return days.size();
    }

    public List<LocalDate> days() {
        return days;
    }

    public LocalDate day(int d) {
        return days.get(d);
    }

    public EngineInput.EmployeeDef employee(int e) {
        return employees.get(e);
    }

    public long employeeId(int e) {
        return employees.get(e).id();
    }

    public long brandProcessAt(int e, int d) {
        return brandProcess[e][d];
    }

    public void setBrandProcess(int e, int d, long brandProcessId) {
        brandProcess[e][d] = brandProcessId;
    }

    public boolean isBlocked(int e, int d) {
        return blocked[e][d];
    }

    public boolean isWeeklyOff(int e, int d) {
        return weeklyOff[e][d];
    }

    public void setWeeklyOff(int e, int d, boolean value) {
        weeklyOff[e][d] = value;
    }

    /** True when this employee-day can still take a brand: not blocked, not off, not taken. */
    public boolean isAvailable(int e, int d) {
        return !blocked[e][d] && !weeklyOff[e][d] && brandProcess[e][d] == 0;
    }

    /** Weekly offs actually taken. Leave and blocks are excluded by construction. */
    public int offCount(int e) {
        int count = 0;
        for (int d = 0; d < days.size(); d++) {
            if (weeklyOff[e][d] && !blocked[e][d]) {
                count++;
            }
        }
        return count;
    }

    /** Consecutive working days immediately before day d. */
    public int streakBefore(int e, int d) {
        int run = 0;
        for (int i = d - 1; i >= 0 && brandProcess[e][i] != 0; i--) {
            run++;
        }
        return run;
    }

    public int weekendShifts(int e) {
        int count = 0;
        for (int d = 0; d < days.size(); d++) {
            if (brandProcess[e][d] != 0 && isWeekend(days.get(d))) {
                count++;
            }
        }
        return count;
    }

    public static boolean isWeekend(LocalDate day) {
        return switch (day.getDayOfWeek()) {
            case SATURDAY, SUNDAY -> true;
            default -> false;
        };
    }

    /** True when this employee has an assignment for that brand-process active on that day. */
    public boolean canServe(int e, long brandProcessId, LocalDate day) {
        List<EngineInput.AssignmentDef> list = assignmentsByEmployee.get(employees.get(e).id());
        if (list == null) {
            return false;
        }
        for (EngineInput.AssignmentDef a : list) {
            if (a.brandProcessId() == brandProcessId && a.activeOn(day)) {
                return true;
            }
        }
        return false;
    }

    public RosterState copy() {
        RosterState copy = new RosterState(input, days);
        for (int e = 0; e < brandProcess.length; e++) {
            System.arraycopy(brandProcess[e], 0, copy.brandProcess[e], 0, brandProcess[e].length);
            System.arraycopy(weeklyOff[e], 0, copy.weeklyOff[e], 0, weeklyOff[e].length);
            System.arraycopy(blocked[e], 0, copy.blocked[e], 0, blocked[e].length);
            System.arraycopy(onLeave[e], 0, copy.onLeave[e], 0, onLeave[e].length);
        }
        return copy;
    }

    public void replaceWith(RosterState other) {
        for (int e = 0; e < brandProcess.length; e++) {
            System.arraycopy(other.brandProcess[e], 0, brandProcess[e], 0, brandProcess[e].length);
            System.arraycopy(other.weeklyOff[e], 0, weeklyOff[e], 0, weeklyOff[e].length);
        }
    }

    public List<RosterPlan.Cell> toCells() {
        List<RosterPlan.Cell> cells = new ArrayList<>(employees.size() * days.size());
        for (int e = 0; e < employees.size(); e++) {
            for (int d = 0; d < days.size(); d++) {
                boolean working = brandProcess[e][d] != 0;
                DayStatus status = working ? DayStatus.WORKING
                        : onLeave[e][d] ? DayStatus.LEAVE
                        : blocked[e][d] ? DayStatus.UNAVAILABLE
                        : DayStatus.WEEKLY_OFF;
                cells.add(new RosterPlan.Cell(
                        employees.get(e).id(),
                        days.get(d),
                        working ? Long.valueOf(brandProcess[e][d]) : null,
                        status));
            }
        }
        return cells;
    }
}
```

## `backend/src/test/java/in/datastraw/roster/engine/RosterGeneratorTest.java`

```java
package in.datastraw.roster.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RosterGeneratorTest {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);

    private static final int MASK_ALL = 127;
    private static final int MASK_MON_SAT = 63;

    @Test
    void sameSeedProducesTheSameRoster() {
        EngineInput input = aurelia(List.of());

        RosterPlan first = new RosterGenerator().generate(input);
        RosterPlan second = new RosterGenerator().generate(input);

        assertThat(second.cells()).isEqualTo(first.cells());
        assertThat(second.score()).isEqualTo(first.score());
    }

    @Test
    void nobodyIsAssignedOnLeaveOrABlockedDay() {
        LocalDate from = LocalDate.of(2026, 3, 10);
        LocalDate to = LocalDate.of(2026, 3, 12);
        EngineInput input = aurelia(List.of(new EngineInput.LeaveDef(1, from, to)));

        RosterPlan plan = new RosterGenerator().generate(input);

        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 1)
                .filteredOn(c -> !c.day().isBefore(from) && !c.day().isAfter(to))
                .allMatch(RosterPlan.Cell::off);

        assertThat(plan.offDays(1))
                .as("three leave days plus five weekly offs")
                .isEqualTo(8);
    }

    @Test
    void weeklyOffsAreExactlyTheForcedNumberAndOnThePreferredDay() {
        RosterPlan plan = new RosterGenerator().generate(aurelia(List.of()));

        assertThat(plan.offDays(1)).isEqualTo(5);
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 1 && c.off())
                .extracting(c -> c.day().getDayOfWeek())
                .containsOnly(DayOfWeek.SUNDAY);
        assertThat(plan.score().consecutive()).isZero();
        assertThat(plan.score().restGap()).isZero();
    }

    @Test
    void aSingleProcessLeavesExactlyThePredictedGap() {
        RosterPlan plan = new RosterGenerator().generate(twoPeopleOnOneProcess());

        assertThat(plan.score().uncovered()).isEqualTo(10);
        assertThat(plan.feasibility().gapLowerBound()).isEqualTo(10);
        assertThat(plan.score().uncovered())
                .as("with one process there is no sharing, so greedy reaches the bound")
                .isEqualTo(plan.feasibility().gapLowerBound());
    }

    @Test
    void aSharedEmployeeCoversOnlyOneProcessPerDay() {
        RosterPlan plan = new RosterGenerator().generate(aurelia(List.of()));

        assertThat(plan.score().uncovered())
                .as("86 required slots minus the 26 days one person can work")
                .isEqualTo(60);
        assertThat(plan.feasibility().gapLowerBound()).isEqualTo(9);
        assertThat(plan.score().uncovered())
                .as("the per-process bound is a floor, never an over-estimate")
                .isGreaterThanOrEqualTo(plan.feasibility().gapLowerBound());
    }

    @Test
    void everyAssignmentIsForAProcessTheEmployeeIsActuallyAssignedTo() {
        RosterPlan plan = new RosterGenerator().generate(aurelia(List.of()));

        assertThat(plan.cells())
                .filteredOn(c -> !c.off())
                .allMatch(c -> c.brandProcessId() != null && c.brandProcessId() >= 1 && c.brandProcessId() <= 3);
    }

    @Test
    void everyNonWorkingDayCarriesAReasonAndEveryWorkingDayAProcess() {
        LocalDate from = LocalDate.of(2026, 3, 10);
        LocalDate to = LocalDate.of(2026, 3, 12);
        RosterPlan plan = new RosterGenerator().generate(
                aurelia(List.of(new EngineInput.LeaveDef(1, from, to))));

        assertThat(plan.cells())
                .allMatch(c -> (c.status() == DayStatus.WORKING) == (c.brandProcessId() != null));
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 1)
                .filteredOn(c -> !c.day().isBefore(from) && !c.day().isAfter(to))
                .allMatch(c -> c.status() == DayStatus.LEAVE);
        assertThat(plan.daysWith(DayStatus.LEAVE)).isEqualTo(3);
        assertThat(plan.daysWith(DayStatus.WORKING))
                .as("one employee, 31 days, five weekly offs and three leave days")
                .isEqualTo(23);
    }

    // ---------- fixtures ----------

    /** Aurelia Skincare: one employee covering CS (365), ACC (all but holidays) and NDR (Mon-Sat). */
    private static EngineInput aurelia(List<EngineInput.LeaveDef> leaves) {
        return new EngineInput(
                MARCH_2026,
                List.of(
                        new EngineInput.BrandProcessDef(1, 1, 1, MASK_ALL, true, 1, 10),
                        new EngineInput.BrandProcessDef(2, 1, 2, MASK_ALL, false, 1, 20),
                        new EngineInput.BrandProcessDef(3, 1, 3, MASK_MON_SAT, false, 1, 30)),
                List.of(employee(1, Set.of(DayOfWeek.SUNDAY))),
                List.of(assignment(1, 1), assignment(1, 2), assignment(1, 3)),
                leaves,
                List.of(new EngineInput.HolidayDef(LocalDate.of(2026, 3, 4), null)),
                List.of(),
                List.of(),
                EngineInput.ScoringWeights.defaults(),
                1234L);
    }

    /** One process needing two people every day, staffed by exactly two. */
    private static EngineInput twoPeopleOnOneProcess() {
        return new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 99, 1, MASK_ALL, true, 2, 10)),
                List.of(
                        employee(1, Set.of(DayOfWeek.SUNDAY)),
                        employee(2, Set.of(DayOfWeek.SATURDAY))),
                List.of(assignment(1, 10), assignment(2, 10)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 42L);
    }

    private static EngineInput.EmployeeDef employee(long id, Set<DayOfWeek> preferred) {
        return new EngineInput.EmployeeDef(
                id, "Employee " + id, 1, EngineInput.WeeklyOffRule.ROLLING_7, 1, preferred, true);
    }

    private static EngineInput.AssignmentDef assignment(long employeeId, long brandProcessId) {
        return new EngineInput.AssignmentDef(
                employeeId, brandProcessId, 100, true, LocalDate.of(2026, 1, 1), null);
    }
}
```

## `backend/src/test/java/in/datastraw/roster/validation/RosterValidatorTest.java`

```java
package in.datastraw.roster.validation;

import static org.assertj.core.api.Assertions.assertThat;

import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterGenerator;
import in.datastraw.roster.engine.RosterPlan;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RosterValidatorTest {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);
    private static final int MASK_ALL = 127;
    private static final int MASK_MON_SAT = 63;
    private static final int MASK_TUE_SUN = 126;

    @Test
    void everyUncoveredSlotIsReportedWithItsDeficit() {
        EngineInput input = aurelia(List.of());
        RosterPlan plan = new RosterGenerator().generate(input);

        List<Conflict> conflicts = validate(input, plan);

        int missing = conflicts.stream()
                .filter(c -> c.type() == ConflictType.UNCOVERED_SLOT
                        || c.type() == ConflictType.UNDER_MIN_HEADCOUNT)
                .mapToInt(Conflict::count)
                .sum();
        assertThat(missing)
                .as("86 required slots minus the 26 days one person can work")
                .isEqualTo(60);
        assertThat(conflicts)
                .filteredOn(c -> c.type() == ConflictType.UNCOVERED_SLOT)
                .allMatch(Conflict::isBlocker);
    }

    @Test
    void partialCoverageIsUnderMinNotUncovered() {
        EngineInput input = twoPeopleOnOneProcess();
        RosterPlan plan = new RosterGenerator().generate(input);

        List<Conflict> conflicts = validate(input, plan);

        assertThat(conflicts)
                .filteredOn(c -> c.type() == ConflictType.UNDER_MIN_HEADCOUNT)
                .isNotEmpty();
        assertThat(conflicts.stream()
                .filter(c -> c.type() == ConflictType.UNCOVERED_SLOT
                        || c.type() == ConflictType.UNDER_MIN_HEADCOUNT)
                .mapToInt(Conflict::count)
                .sum())
                .isEqualTo(10);
    }

    @Test
    void workingOnApprovedLeaveIsABlocker() {
        LocalDate onLeave = LocalDate.of(2026, 3, 10);
        EngineInput input = aurelia(List.of(new EngineInput.LeaveDef(1, onLeave, onLeave)));
        RosterPlan generated = new RosterGenerator().generate(input);

        RosterPlan tampered = replace(generated, 1, onLeave, 1L);
        List<Conflict> conflicts = validate(input, tampered);

        assertThat(conflicts)
                .filteredOn(c -> c.type() == ConflictType.LEAVE_CLASH)
                .singleElement()
                .satisfies(c -> {
                    assertThat(c.severity()).isEqualTo(Severity.BLOCKER);
                    assertThat(c.day()).isEqualTo(onLeave);
                    assertThat(c.employeeId()).isEqualTo(1L);
                });
    }

    @Test
    void theSameEmployeeTwiceOnOneDayIsADoubleBooking() {
        EngineInput input = aurelia(List.of());
        RosterPlan generated = new RosterGenerator().generate(input);

        List<RosterPlan.Cell> cells = new ArrayList<>(generated.cells());
        cells.add(new RosterPlan.Cell(1, LocalDate.of(2026, 3, 10), 2L, DayStatus.WORKING));
        RosterPlan tampered = new RosterPlan(generated.month(), cells,
                generated.score(), generated.feasibility());

        assertThat(validate(input, tampered))
                .filteredOn(c -> c.type() == ConflictType.DOUBLE_BOOKED)
                .singleElement()
                .satisfies(c -> assertThat(c.severity()).isEqualTo(Severity.BLOCKER));
    }

    @Test
    void aFullyCoveredRosterHasNoConflictsAtAll() {
        EngineInput input = twoClosedProcesses();
        RosterPlan plan = new RosterGenerator().generate(input);

        assertThat(validate(input, plan)).isEmpty();
    }

    @Test
    void aGapComesWithTheNameOfAnAvailableBackup() {
        LocalDate gap = LocalDate.of(2026, 3, 10);
        EngineInput input = backupOnWeeklyOff(gap);
        RosterPlan plan = new RosterGenerator().generate(input);

        Conflict uncovered = validate(input, plan).stream()
                .filter(c -> c.type() == ConflictType.UNCOVERED_SLOT && gap.equals(c.day()))
                .findFirst()
                .orElseThrow();

        assertThat(uncovered.suggestion())
                .as("Employee 1 is on leave, so the only candidate left is Employee 2")
                .isEqualTo("Cover with Employee 2");
    }

    // ---------- fixtures ----------

    private static List<Conflict> validate(EngineInput input, RosterPlan plan) {
        return new RosterValidator(input, new DemandGrid(input)).validate(plan);
    }

    private static RosterPlan replace(RosterPlan plan, long employeeId, LocalDate day, Long brandProcessId) {
        List<RosterPlan.Cell> cells = plan.cells().stream()
                .map(c -> c.employeeId() == employeeId && c.day().equals(day)
                        ? new RosterPlan.Cell(employeeId, day, brandProcessId,
                                brandProcessId == null ? DayStatus.WEEKLY_OFF : DayStatus.WORKING)
                        : c)
                .toList();
        return new RosterPlan(plan.month(), cells, plan.score(), plan.feasibility());
    }

    /** One employee covering CS (365), ACC (all but holidays) and NDR (Mon-Sat). */
    private static EngineInput aurelia(List<EngineInput.LeaveDef> leaves) {
        return new EngineInput(
                MARCH_2026,
                List.of(
                        new EngineInput.BrandProcessDef(1, 1, 1, MASK_ALL, true, 1, 10),
                        new EngineInput.BrandProcessDef(2, 1, 2, MASK_ALL, false, 1, 20),
                        new EngineInput.BrandProcessDef(3, 1, 3, MASK_MON_SAT, false, 1, 30)),
                List.of(employee(1, "Employee 1", Set.of(DayOfWeek.SUNDAY))),
                List.of(assignment(1, 1), assignment(1, 2), assignment(1, 3)),
                leaves,
                List.of(new EngineInput.HolidayDef(LocalDate.of(2026, 3, 4), null)),
                List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 1234L);
    }

    /** One process needing two people every day, staffed by exactly two. */
    private static EngineInput twoPeopleOnOneProcess() {
        return new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 99, 1, MASK_ALL, true, 2, 10)),
                List.of(
                        employee(1, "Employee 1", Set.of(DayOfWeek.SUNDAY)),
                        employee(2, "Employee 2", Set.of(DayOfWeek.SATURDAY))),
                List.of(assignment(1, 10), assignment(2, 10)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 42L);
    }

    /** Two processes, each closed on its owner's off day, so coverage is complete. */
    private static EngineInput twoClosedProcesses() {
        return new EngineInput(
                MARCH_2026,
                List.of(
                        new EngineInput.BrandProcessDef(20, 50, 1, MASK_MON_SAT, true, 1, 10),
                        new EngineInput.BrandProcessDef(21, 51, 1, MASK_TUE_SUN, true, 1, 20)),
                List.of(
                        employee(1, "Employee 1", Set.of(DayOfWeek.SUNDAY)),
                        employee(2, "Employee 2", Set.of(DayOfWeek.MONDAY))),
                List.of(assignment(1, 20), assignment(2, 21)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 7L);
    }

    /**
     * One process with two owners. Employee 1 is on leave on the gap day and Employee 2
     * happens to be on their weekly off that same day, so the gap is real and the only
     * person who could take it is the one on the weekly off.
     */
    private static EngineInput backupOnWeeklyOff(LocalDate leave) {
        return new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(20, 50, 1, MASK_ALL, true, 1, 10)),
                List.of(
                        employee(1, "Employee 1", Set.of(DayOfWeek.SUNDAY)),
                        employee(2, "Employee 2", Set.of(DayOfWeek.TUESDAY))),
                List.of(assignment(1, 20), assignment(2, 20)),
                List.of(new EngineInput.LeaveDef(1, leave, leave)),
                List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 11L);
    }

    private static EngineInput.EmployeeDef employee(long id, String name, Set<DayOfWeek> preferred) {
        return new EngineInput.EmployeeDef(
                id, name, 1, EngineInput.WeeklyOffRule.ROLLING_7, 1, preferred, true);
    }

    private static EngineInput.AssignmentDef assignment(long employeeId, long brandProcessId) {
        return new EngineInput.AssignmentDef(
                employeeId, brandProcessId, 100, true, LocalDate.of(2026, 1, 1), null);
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/Pod.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A delivery pod. Employees belong to exactly one pod, and a pod lead is an employee.
 *
 * The lead is stored as a plain id rather than a {@code @ManyToOne} because pod and
 * employee reference each other (pod.lead_employee_id -> employee.id and
 * employee.pod_id -> pod.id). Keeping one side as an id avoids a circular fetch and
 * keeps the entity usable without a session.
 */
@Entity
@Table(name = "pod")
public class Pod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(length = 255)
    private String description;

    @Column(name = "lead_employee_id")
    private Long leadEmployeeId;

    protected Pod() {
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Long getLeadEmployeeId() {
        return leadEmployeeId;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/Employee.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * A person who can be rostered.
 *
 * Employment status and employment type are stored as strings. MySQL's native ENUM
 * is validated by the database, and mapping it as a Java enum would make Hibernate's
 * schema validation depend on the exact enum declaration order. Converting at the
 * boundary keeps the mapping strict without that coupling.
 */
@Entity
@Table(name = "employee")
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 16)
    private String code;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "pod_id", nullable = false)
    private Long podId;

    @Column(name = "role_title", length = 60)
    private String roleTitle;

    @Column(name = "employment_type", nullable = false, length = 20)
    private String employmentType;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "joined_on")
    private LocalDate joinedOn;

    protected Employee() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public Long getPodId() {
        return podId;
    }

    public String getRoleTitle() {
        return roleTitle;
    }

    public String getEmploymentType() {
        return employmentType;
    }

    public String getStatus() {
        return status;
    }

    public LocalDate getJoinedOn() {
        return joinedOn;
    }

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }

    public boolean isBench() {
        return "BENCH".equals(status);
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/Brand.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A client brand. Demand is never keyed on a brand directly, only on brand-process. */
@Entity
@Table(name = "brand")
public class Brand {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 12)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "owning_pod_id")
    private Long owningPodId;

    @Column(nullable = false, length = 40)
    private String timezone;

    @Column(nullable = false, length = 20)
    private String status;

    protected Brand() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public Long getOwningPodId() {
        return owningPodId;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getStatus() {
        return status;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/BusinessProcess.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A service process (CS, ACC, NDR, Retention, Catalog).
 *
 * The class is called BusinessProcess, not Process, because java.lang.Process is
 * imported implicitly in every compilation unit and would shadow the entity.
 */
@Entity
@Table(name = "process")
public class BusinessProcess {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 16)
    private String code;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(length = 255)
    private String description;

    protected BusinessProcess() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/OperatingCalendar.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Opening days for a brand-process.
 *
 * weekday_mask is a bit set: bit 0 = Monday ... bit 6 = Sunday. It is declared as a
 * TINYINT UNSIGNED in MySQL, so the column definition is pinned here to keep
 * ddl-auto=validate honest about the unsigned range.
 */
@Entity
@Table(name = "operating_calendar")
public class OperatingCalendar {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 24)
    private String code;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "weekday_mask", nullable = false, columnDefinition = "tinyint unsigned")
    private Integer weekdayMask;

    @Column(name = "works_on_public_holiday", nullable = false)
    private Boolean worksOnPublicHoliday;

    protected OperatingCalendar() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public Integer getWeekdayMask() {
        return weekdayMask;
    }

    public Boolean getWorksOnPublicHoliday() {
        return worksOnPublicHoliday;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/BrandProcess.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The unit of demand: one brand running one process.
 *
 * A brand can run several processes with different calendars and minimum headcounts
 * (Aurelia runs CS 365 days and NDR Monday-Saturday), so everything downstream -
 * assignments, coverage, conflicts - is keyed on this id, never on brand_id alone.
 */
@Entity
@Table(name = "brand_process")
public class BrandProcess {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "brand_id", nullable = false)
    private Long brandId;

    @Column(name = "process_id", nullable = false)
    private Long processId;

    @Column(name = "operating_calendar_id", nullable = false)
    private Long operatingCalendarId;

    @Column(name = "min_headcount", nullable = false)
    private Integer minHeadcount;

    @Column(nullable = false)
    private Integer priority;

    protected BrandProcess() {
    }

    public Long getId() {
        return id;
    }

    public Long getBrandId() {
        return brandId;
    }

    public Long getProcessId() {
        return processId;
    }

    public Long getOperatingCalendarId() {
        return operatingCalendarId;
    }

    public Integer getMinHeadcount() {
        return minHeadcount;
    }

    public Integer getPriority() {
        return priority;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/Assignment.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * The share of an employee's capacity promised to one brand-process.
 *
 * allocation_pct is a percentage, not a headcount: Manish holds 100% on one process
 * and 20% on another, which is the seeded 120% over-allocation the feasibility report
 * has to surface rather than silently normalise.
 */
@Entity
@Table(name = "assignment")
public class Assignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "brand_process_id", nullable = false)
    private Long brandProcessId;

    @Column(name = "allocation_pct", nullable = false)
    private Integer allocationPct;

    @Column(name = "is_primary", nullable = false)
    private Boolean primary;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    protected Assignment() {
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public Long getBrandProcessId() {
        return brandProcessId;
    }

    public Integer getAllocationPct() {
        return allocationPct;
    }

    public Boolean getPrimary() {
        return primary;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    /** True when the assignment overlaps [from, to] at all. */
    public boolean overlaps(LocalDate from, LocalDate to) {
        return !effectiveFrom.isAfter(to) && (effectiveTo == null || !effectiveTo.isBefore(from));
    }

    /** True on a specific day. Used when the engine asks "can this person serve this process today?". */
    public boolean activeOn(LocalDate day) {
        return !day.isBefore(effectiveFrom) && (effectiveTo == null || !day.isAfter(effectiveTo));
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/WeeklyOffPolicy.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One row per employee, keyed by employee_id.
 *
 * preferred_days is a comma-separated list such as "SUN" or "WED,THU". It is parsed in
 * the assembler, because the engine wants a Set&lt;DayOfWeek&gt; and the database wants a
 * short readable string.
 */
@Entity
@Table(name = "weekly_off_policy")
public class WeeklyOffPolicy {

    @Id
    @Column(name = "employee_id")
    private Long employeeId;

    @Column(nullable = false, length = 20)
    private String rule;

    @Column(name = "offs_per_week", nullable = false)
    private Integer offsPerWeek;

    @Column(name = "preferred_days", nullable = false, length = 20)
    private String preferredDays;

    @Column(nullable = false)
    private Boolean flexible;

    protected WeeklyOffPolicy() {
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getRule() {
        return rule;
    }

    public Integer getOffsPerWeek() {
        return offsPerWeek;
    }

    public String getPreferredDays() {
        return preferredDays;
    }

    public Boolean getFlexible() {
        return flexible;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/LeaveRequest.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * Leave requested by an employee.
 *
 * Only APPROVED leave is allowed to reduce capacity. PENDING must never block a day:
 * the seeded Ishita Roy request for 20-21 March 2026 is deliberately PENDING, and a
 * roster that treats it as approved would quietly lose two days of cover.
 */
@Entity
@Table(name = "leave_request")
public class LeaveRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "leave_type", nullable = false, length = 20)
    private String leaveType;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "to_date", nullable = false)
    private LocalDate toDate;

    @Column(length = 255)
    private String reason;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "override_blocker", nullable = false)
    private Boolean overrideBlocker;

    protected LeaveRequest() {
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getLeaveType() {
        return leaveType;
    }

    public LocalDate getFromDate() {
        return fromDate;
    }

    public LocalDate getToDate() {
        return toDate;
    }

    public String getReason() {
        return reason;
    }

    public String getStatus() {
        return status;
    }

    public Boolean getOverrideBlocker() {
        return overrideBlocker;
    }

    public boolean isApproved() {
        return "APPROVED".equals(status);
    }

    public boolean covers(LocalDate day) {
        return !day.isBefore(fromDate) && !day.isAfter(toDate);
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/PublicHoliday.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * A public holiday, either company-wide (brand_id NULL) or scoped to one brand.
 *
 * A brand-scoped holiday only closes that brand's processes. The seed has Aurelia
 * founder day on 2026-03-19, which must not close Nordic's processes on the same day.
 */
@Entity
@Table(name = "public_holiday")
public class PublicHoliday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate day;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "brand_id")
    private Long brandId;

    protected PublicHoliday() {
    }

    public Long getId() {
        return id;
    }

    public LocalDate getDay() {
        return day;
    }

    public String getName() {
        return name;
    }

    public Long getBrandId() {
        return brandId;
    }

    public boolean isCompanyWide() {
        return brandId == null;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/CoverageOverride.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * A one-day change to a brand-process's required headcount.
 *
 * The seeded example is Nordic CS needing 3 people on 2026-03-16 for a campaign
 * launch. Overrides win over min_headcount but never over a closed calendar day.
 */
@Entity
@Table(name = "coverage_override")
public class CoverageOverride {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "brand_process_id", nullable = false)
    private Long brandProcessId;

    @Column(nullable = false)
    private LocalDate day;

    @Column(name = "required_headcount", nullable = false)
    private Integer requiredHeadcount;

    @Column(length = 255)
    private String reason;

    protected CoverageOverride() {
    }

    public Long getId() {
        return id;
    }

    public Long getBrandProcessId() {
        return brandProcessId;
    }

    public LocalDate getDay() {
        return day;
    }

    public Integer getRequiredHeadcount() {
        return requiredHeadcount;
    }

    public String getReason() {
        return reason;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/AvailabilityBlock.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * Non-leave unavailability: training, meetings, personal time.
 *
 * Modelled separately from leave because it does not need approval and must not appear
 * in leave balances, but it removes capacity in exactly the same way.
 */
@Entity
@Table(name = "availability_block")
public class AvailabilityBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "to_date", nullable = false)
    private LocalDate toDate;

    @Column(nullable = false, length = 20)
    private String kind;

    @Column(length = 255)
    private String note;

    protected AvailabilityBlock() {
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public LocalDate getFromDate() {
        return fromDate;
    }

    public LocalDate getToDate() {
        return toDate;
    }

    public String getKind() {
        return kind;
    }

    public String getNote() {
        return note;
    }

    public boolean covers(LocalDate day) {
        return !day.isBefore(fromDate) && !day.isAfter(toDate);
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/Roster.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One generated version of one month's roster.
 *
 * roster_month is CHAR(7) ("2026-03") rather than a date, because a roster is a
 * month-long artefact and a date column invites timezone bugs at month boundaries.
 * The unique key (roster_month, version) is what makes regeneration additive: a new
 * run becomes version 2 instead of overwriting the plan managers already reviewed.
 */
@Entity
@Table(name = "roster")
public class Roster {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "roster_month", nullable = false, length = 7, columnDefinition = "char(7)")
    private String rosterMonth;

    @Column(nullable = false)
    private Integer version;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "config_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String configHash;

    @Column(nullable = false)
    private Long seed;

    @Column(name = "scoring_version", nullable = false)
    private Integer scoringVersion;

    private Long score;

    @Column(name = "gap_lower_bound")
    private Integer gapLowerBound;

    protected Roster() {
    }

    public Roster(String rosterMonth, int version, String configHash, long seed,
            int scoringVersion, long score, int gapLowerBound) {
        this.rosterMonth = rosterMonth;
        this.version = version;
        this.status = "DRAFT";
        this.configHash = configHash;
        this.seed = seed;
        this.scoringVersion = scoringVersion;
        this.score = score;
        this.gapLowerBound = gapLowerBound;
    }

    public Long getId() {
        return id;
    }

    public String getRosterMonth() {
        return rosterMonth;
    }

    public Integer getVersion() {
        return version;
    }

    public String getStatus() {
        return status;
    }

    public String getConfigHash() {
        return configHash;
    }

    public Long getSeed() {
        return seed;
    }

    public Integer getScoringVersion() {
        return scoringVersion;
    }

    public Long getScore() {
        return score;
    }

    public Integer getGapLowerBound() {
        return gapLowerBound;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/RosterDay.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * One employee on one day.
 *
 * The database check constraint ck_rd_brand is the same invariant the engine's
 * RosterPlan.Cell enforces in memory: brand_id is present exactly when status is
 * WORKING. Keeping both makes a corrupt row impossible to write from either side.
 */
@Entity
@Table(name = "roster_day")
public class RosterDay {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "roster_id", nullable = false)
    private Long rosterId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(nullable = false)
    private LocalDate day;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "brand_id")
    private Long brandId;

    @Column(name = "is_manual", nullable = false)
    private Boolean manual;

    @Column(length = 255)
    private String note;

    protected RosterDay() {
    }

    public RosterDay(Long rosterId, Long employeeId, LocalDate day, String status,
            Long brandId, String note) {
        this.rosterId = rosterId;
        this.employeeId = employeeId;
        this.day = day;
        this.status = status;
        this.brandId = brandId;
        this.manual = false;
        this.note = note;
    }

    public Long getId() {
        return id;
    }

    public Long getRosterId() {
        return rosterId;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public LocalDate getDay() {
        return day;
    }

    public String getStatus() {
        return status;
    }

    public Long getBrandId() {
        return brandId;
    }

    public Boolean getManual() {
        return manual;
    }

    public String getNote() {
        return note;
    }
}
```

## `backend/src/main/java/in/datastraw/roster/domain/RosterCoverage.java`

```java
package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Required versus covered headcount per brand-process per day.
 *
 * This table is the audit trail for the coverage claim: summing
 * (required_headcount - covered) over a roster must equal the engine's uncovered
 * score. If the two ever disagree, either the roster or the report is lying, and the
 * integration test fails instead of the discrepancy reaching a manager.
 */
@Entity
@Table(name = "roster_coverage")
@IdClass(RosterCoverage.Key.class)
public class RosterCoverage {

    @Id
    @Column(name = "roster_id")
    private Long rosterId;

    @Id
    @Column(name = "brand_process_id")
    private Long brandProcessId;

    @Id
    @Column(name = "day")
    private LocalDate day;

    @Column(name = "required_headcount", nullable = false)
    private Integer requiredHeadcount;

    @Column(nullable = false)
    private Integer covered;

    protected RosterCoverage() {
    }

    public RosterCoverage(Long rosterId, Long brandProcessId, LocalDate day,
            int requiredHeadcount, int covered) {
        this.rosterId = rosterId;
        this.brandProcessId = brandProcessId;
        this.day = day;
        this.requiredHeadcount = requiredHeadcount;
        this.covered = covered;
    }

    public Long getRosterId() {
        return rosterId;
    }

    public Long getBrandProcessId() {
        return brandProcessId;
    }

    public LocalDate getDay() {
        return day;
    }

    public Integer getRequiredHeadcount() {
        return requiredHeadcount;
    }

    public Integer getCovered() {
        return covered;
    }

    public int deficit() {
        return Math.max(0, requiredHeadcount - covered);
    }

    /** Composite key. Hibernate needs a no-arg constructor and stable equals/hashCode. */
    public static class Key implements Serializable {

        private Long rosterId;
        private Long brandProcessId;
        private LocalDate day;

        public Key() {
        }

        public Key(Long rosterId, Long brandProcessId, LocalDate day) {
            this.rosterId = rosterId;
            this.brandProcessId = brandProcessId;
            this.day = day;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return Objects.equals(rosterId, key.rosterId)
                    && Objects.equals(brandProcessId, key.brandProcessId)
                    && Objects.equals(day, key.day);
        }

        @Override
        public int hashCode() {
            return Objects.hash(rosterId, brandProcessId, day);
        }
    }
}
```

## `backend/src/main/java/in/datastraw/roster/repository/EmployeeRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Employee;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    List<Employee> findAllByOrderByIdAsc();

    List<Employee> findByStatusOrderByIdAsc(String status);

    Optional<Employee> findByCode(String code);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/BrandProcessRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.BrandProcess;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BrandProcessRepository extends JpaRepository<BrandProcess, Long> {

    List<BrandProcess> findAllByOrderByIdAsc();
}
```

## `backend/src/main/java/in/datastraw/roster/repository/OperatingCalendarRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.OperatingCalendar;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OperatingCalendarRepository extends JpaRepository<OperatingCalendar, Long> {

    List<OperatingCalendar> findAllByOrderByIdAsc();
}
```

## `backend/src/main/java/in/datastraw/roster/repository/AssignmentRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Assignment;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AssignmentRepository extends JpaRepository<Assignment, Long> {

    /**
     * Assignments that overlap the requested month. Filtering in SQL keeps the engine
     * input small even when the assignment table grows to years of history.
     */
    @Query("""
            select a from Assignment a
            where a.effectiveFrom <= :to
              and (a.effectiveTo is null or a.effectiveTo >= :from)
            order by a.employeeId, a.brandProcessId
            """)
    List<Assignment> findOverlapping(@Param("from") LocalDate from, @Param("to") LocalDate to);

    List<Assignment> findAllByOrderByEmployeeIdAscBrandProcessIdAsc();
}
```

## `backend/src/main/java/in/datastraw/roster/repository/WeeklyOffPolicyRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.WeeklyOffPolicy;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WeeklyOffPolicyRepository extends JpaRepository<WeeklyOffPolicy, Long> {

    List<WeeklyOffPolicy> findAll();
}
```

## `backend/src/main/java/in/datastraw/roster/repository/LeaveRequestRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.LeaveRequest;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {

    /**
     * Only APPROVED leave that overlaps the month. PENDING is deliberately absent:
     * a request nobody has approved must not reduce cover.
     */
    List<LeaveRequest> findByStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual(
            String status, LocalDate to, LocalDate from);

    List<LeaveRequest> findByStatusOrderByIdAsc(String status);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/PublicHolidayRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.PublicHoliday;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PublicHolidayRepository extends JpaRepository<PublicHoliday, Long> {

    List<PublicHoliday> findByDayBetweenOrderByDayAsc(LocalDate from, LocalDate to);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/CoverageOverrideRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.CoverageOverride;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoverageOverrideRepository extends JpaRepository<CoverageOverride, Long> {

    List<CoverageOverride> findByDayBetweenOrderByDayAsc(LocalDate from, LocalDate to);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/AvailabilityBlockRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.AvailabilityBlock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AvailabilityBlockRepository extends JpaRepository<AvailabilityBlock, Long> {

    @Query("""
            select b from AvailabilityBlock b
            where b.fromDate <= :to and b.toDate >= :from
            order by b.employeeId, b.fromDate
            """)
    List<AvailabilityBlock> findOverlapping(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/RosterRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Roster;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RosterRepository extends JpaRepository<Roster, Long> {

    @Query("select coalesce(max(r.version), 0) from Roster r where r.rosterMonth = :month")
    int maxVersion(@Param("month") String month);

    List<Roster> findByRosterMonthOrderByVersionDesc(String month);

    Optional<Roster> findByRosterMonthAndVersion(String month, int version);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/RosterDayRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.RosterDay;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RosterDayRepository extends JpaRepository<RosterDay, Long> {

    List<RosterDay> findByRosterIdOrderByEmployeeIdAscDayAsc(Long rosterId);

    long countByRosterId(Long rosterId);

    long countByRosterIdAndStatus(Long rosterId, String status);

    long countByRosterIdAndEmployeeIdAndStatus(Long rosterId, Long employeeId, String status);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/RosterCoverageRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.RosterCoverage;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RosterCoverageRepository extends JpaRepository<RosterCoverage, RosterCoverage.Key> {

    List<RosterCoverage> findByRosterIdOrderByDayAscBrandProcessIdAsc(Long rosterId);

    long countByRosterId(Long rosterId);
}
```

## `backend/src/main/java/in/datastraw/roster/repository/PodRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Pod;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PodRepository extends JpaRepository<Pod, Long> {

    List<Pod> findAllByOrderByIdAsc();
}
```

## `backend/src/main/java/in/datastraw/roster/repository/BrandRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Brand;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BrandRepository extends JpaRepository<Brand, Long> {

    List<Brand> findAllByOrderByIdAsc();
}
```

## `backend/src/main/java/in/datastraw/roster/repository/BusinessProcessRepository.java`

```java
package in.datastraw.roster.repository;

import in.datastraw.roster.domain.BusinessProcess;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BusinessProcessRepository extends JpaRepository<BusinessProcess, Long> {

    List<BusinessProcess> findAllByOrderByIdAsc();
}
```

## `backend/src/main/java/in/datastraw/roster/service/ConfigHasher.java`

```java
package in.datastraw.roster.service;

import in.datastraw.roster.engine.EngineInput;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * A stable fingerprint of everything that can change a roster.
 *
 * Two runs with the same hash and the same seed must produce the same plan. Storing
 * the hash on the roster row makes that checkable months later, when the employee
 * table has moved on and the original input is no longer obvious.
 */
public final class ConfigHasher {

    private ConfigHasher() {
    }

    public static String hash(EngineInput input) {
        StringBuilder canonical = new StringBuilder(4096);
        canonical.append(input.month()).append('|').append(input.seed()).append('\n');

        input.brandProcesses().forEach(bp -> canonical
                .append("bp:").append(bp.id())
                .append(':').append(bp.brandId())
                .append(':').append(bp.processId())
                .append(':').append(bp.weekdayMask())
                .append(':').append(bp.worksOnPublicHoliday())
                .append(':').append(bp.minHeadcount())
                .append(':').append(bp.priority())
                .append('\n'));

        input.employees().forEach(e -> canonical
                .append("emp:").append(e.id())
                .append(':').append(e.name())
                .append(':').append(e.podId())
                .append(':').append(e.rule())
                .append(':').append(e.offsPerWeek())
                .append(':').append(e.preferredOffDays())
                .append(':').append(e.flexible())
                .append('\n'));

        input.assignments().forEach(a -> canonical
                .append("asg:").append(a.employeeId())
                .append(':').append(a.brandProcessId())
                .append(':').append(a.allocationPct())
                .append(':').append(a.primary())
                .append(':').append(a.effectiveFrom())
                .append(':').append(a.effectiveTo())
                .append('\n'));

        input.leaves().forEach(l -> canonical
                .append("leave:").append(l.employeeId())
                .append(':').append(l.from())
                .append(':').append(l.to())
                .append('\n'));

        input.holidays().forEach(h -> canonical
                .append("hol:").append(h.day())
                .append(':').append(h.brandId())
                .append('\n'));

        input.overrides().forEach(o -> canonical
                .append("ovr:").append(o.brandProcessId())
                .append(':').append(o.day())
                .append(':').append(o.requiredHeadcount())
                .append('\n'));

        input.blocks().forEach(b -> canonical
                .append("blk:").append(b.employeeId())
                .append(':').append(b.from())
                .append(':').append(b.to())
                .append('\n'));

        EngineInput.ScoringWeights w = input.weights();
        canonical.append("w:").append(w.uncovered())
                .append(':').append(w.underMin())
                .append(':').append(w.consecutive())
                .append(':').append(w.restGap())
                .append(':').append(w.preferenceMiss())
                .append(':').append(w.weekendImbalance())
                .append(':').append(w.offSpread());

        return sha256(canonical.toString());
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM", e);
        }
    }
}
```

## `backend/src/main/java/in/datastraw/roster/service/EngineInputAssembler.java`

```java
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
```

## `backend/src/main/java/in/datastraw/roster/service/RosterPersistenceService.java`

```java
package in.datastraw.roster.service;

import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.repository.RosterRepository;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes one generated plan as a new roster version.
 *
 * The header goes through JPA so the version and hash are managed in one place. The
 * two child tables use a JDBC batch instead: roster_day is ~1,000 rows and
 * roster_coverage is ~1,900, and a per-row merge would issue a SELECT before every
 * INSERT. A batch keeps generation interactive.
 *
 * Nothing is updated in place. A rerun creates version n+1, which is what lets a
 * manager compare March v1 with March v2 after a leave approval.
 */
@Service
public class RosterPersistenceService {

    private static final String DAY_SQL = """
            INSERT INTO roster_day (roster_id, employee_id, day, status, brand_id, is_manual, note)
            VALUES (?, ?, ?, ?, ?, FALSE, NULL)
            """;

    private static final String COVERAGE_SQL = """
            INSERT INTO roster_coverage (roster_id, brand_process_id, day, required_headcount, covered)
            VALUES (?, ?, ?, ?, ?)
            """;

    private final RosterRepository rosters;
    private final JdbcTemplate jdbc;

    public RosterPersistenceService(RosterRepository rosters, JdbcTemplate jdbc) {
        this.rosters = rosters;
        this.jdbc = jdbc;
    }

    @Transactional
    public PersistedRoster persist(EngineInput input, RosterPlan plan) {
        String month = plan.month().toString();
        int version = rosters.maxVersion(month) + 1;
        String configHash = ConfigHasher.hash(input);

        Roster roster = rosters.save(new Roster(
                month,
                version,
                configHash,
                input.seed(),
                1,
                plan.score().total(),
                plan.feasibility().gapLowerBound()));
        long rosterId = roster.getId();

        Map<Long, Long> brandByBrandProcess = new HashMap<>();
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            brandByBrandProcess.put(bp.id(), bp.brandId());
        }

        List<Object[]> dayRows = new ArrayList<>(plan.cells().size());
        Map<Long, Map<LocalDate, Integer>> covered = new HashMap<>();
        for (RosterPlan.Cell cell : plan.cells()) {
            Long brandId = null;
            if (cell.status() == DayStatus.WORKING) {
                brandId = brandByBrandProcess.get(cell.brandProcessId());
                if (brandId == null) {
                    throw new IllegalStateException(
                            "Plan contains brand-process " + cell.brandProcessId()
                                    + " which is not in the engine input");
                }
                covered.computeIfAbsent(cell.brandProcessId(), k -> new HashMap<>())
                        .merge(cell.day(), 1, Integer::sum);
            }
            dayRows.add(new Object[] {
                    rosterId,
                    cell.employeeId(),
                    Date.valueOf(cell.day()),
                    cell.status().name(),
                    brandId
            });
        }
        jdbc.batchUpdate(DAY_SQL, dayRows);

        DemandGrid grid = new DemandGrid(input);
        List<Object[]> coverageRows = new ArrayList<>();
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            Map<LocalDate, Integer> perDay = covered.getOrDefault(bp.id(), Map.of());
            for (LocalDate day : grid.days()) {
                int required = grid.required(bp.id(), day);
                if (required == 0) {
                    continue;
                }
                coverageRows.add(new Object[] {
                        rosterId,
                        bp.id(),
                        Date.valueOf(day),
                        required,
                        perDay.getOrDefault(day, 0)
                });
            }
        }
        jdbc.batchUpdate(COVERAGE_SQL, coverageRows);

        return new PersistedRoster(rosterId, version, dayRows.size(), coverageRows.size(),
                plan.score().uncovered());
    }

    public record PersistedRoster(
            long rosterId,
            int version,
            int dayRows,
            int coverageRows,
            int uncoveredPersonDays) {
    }
}
```

## `backend/src/main/java/in/datastraw/roster/service/RosterPipelineService.java`

```java
package in.datastraw.roster.service;

import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterGenerator;
import in.datastraw.roster.engine.RosterPlan;
import java.time.YearMonth;
import org.springframework.stereotype.Service;

/**
 * The one call the web layer needs: month in, persisted roster out.
 *
 * The engine is constructed per run rather than injected, because it holds no state
 * and must stay usable from a plain unit test without a Spring context.
 */
@Service
public class RosterPipelineService {

    private final EngineInputAssembler assembler;
    private final RosterPersistenceService persistence;

    public RosterPipelineService(EngineInputAssembler assembler,
            RosterPersistenceService persistence) {
        this.assembler = assembler;
        this.persistence = persistence;
    }

    public PipelineResult generateAndPersist(YearMonth month, long seed) {
        EngineInput input = assembler.assemble(month, seed);
        RosterPlan plan = new RosterGenerator().generate(input);
        RosterPersistenceService.PersistedRoster persisted = persistence.persist(input, plan);
        return new PipelineResult(input, plan, persisted);
    }

    public record PipelineResult(
            EngineInput input,
            RosterPlan plan,
            RosterPersistenceService.PersistedRoster persisted) {
    }
}
```

## `backend/src/test/java/in/datastraw/roster/RosterPipelineIT.java`

```java
package in.datastraw.roster;

import static org.assertj.core.api.Assertions.assertThat;

import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterCoverage;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterGenerator;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.RosterCoverageRepository;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.service.ConfigHasher;
import in.datastraw.roster.service.EngineInputAssembler;
import in.datastraw.roster.service.RosterPipelineService;
import in.datastraw.roster.service.RosterPipelineService.PipelineResult;
import in.datastraw.roster.service.RosterPersistenceService.PersistedRoster;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The test that makes the whole build defensible: the engine is run against the real
 * 34-employee seed on MySQL 8.4, not against a hand-built fixture.
 *
 * It asserts three independent things:
 *
 *   - the assembler applies the business rules (32 rostered, bench and unallocated
 *     people excluded, PENDING leave ignored, APPROVED leave honoured);
 *   - the persisted rows match the plan exactly, including the coverage deficit;
 *   - the same seed reproduces the same roster.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RosterPipelineIT {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);
    private static final YearMonth FEBRUARY_2026 = YearMonth.of(2026, 2);
    private static final long SEED = 20260301L;

    private static final int ROSTERED_EMPLOYEES = 32;
    private static final int BRAND_PROCESSES = 61;
    private static final int DAYS_IN_MARCH = 31;
    private static final int MARCH_ROSTER_DAYS = ROSTERED_EMPLOYEES * DAYS_IN_MARCH;

    @Autowired
    private EngineInputAssembler assembler;

    @Autowired
    private RosterPipelineService pipeline;

    @Autowired
    private RosterRepository rosters;

    @Autowired
    private RosterDayRepository rosterDays;

    @Autowired
    private RosterCoverageRepository coverage;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theRealDatasetAssemblesToThirtyTwoRosteredEmployeesAndSixtyOneProcesses() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);

        assertThat(input.employees()).hasSize(ROSTERED_EMPLOYEES);
        assertThat(input.brandProcesses()).hasSize(BRAND_PROCESSES);
        assertThat(input.assignments()).hasSize(62);
        assertThat(input.employees())
                .as("Farhan Qureshi has no assignment and Kabir Anand is on the bench")
                .extracting(EngineInput.EmployeeDef::id)
                .doesNotContain(6L, 34L);
        assertThat(input.leaves())
                .as("there is no APPROVED leave inside March 2026")
                .isEmpty();
    }

    @Test
    void unallocatedActiveEmployeesAreReportedInsteadOfRosteredAsWeeklyOff() {
        List<Employee> unallocated = assembler.unallocated(MARCH_2026);

        assertThat(unallocated)
                .extracting(Employee::getFullName)
                .containsExactly("Farhan Qureshi");
    }

    @Test
    void pendingLeaveDoesNotReduceCapacity() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);
        RosterPlan plan = new RosterGenerator().generate(input);

        LocalDate from = LocalDate.of(2026, 3, 20);
        LocalDate to = LocalDate.of(2026, 3, 21);

        assertThat(input.leaves())
                .as("Ishita Roy's 20-21 March request is still PENDING")
                .noneMatch(l -> l.employeeId() == 13);
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 13
                        && !c.day().isBefore(from) && !c.day().isAfter(to))
                .noneMatch(c -> c.status() == DayStatus.LEAVE);
    }

    @Test
    void approvedLeaveIsHonouredOnTheRealDataset() {
        EngineInput input = assembler.assemble(FEBRUARY_2026, SEED);
        RosterPlan plan = new RosterGenerator().generate(input);

        LocalDate from = LocalDate.of(2026, 2, 10);
        LocalDate to = LocalDate.of(2026, 2, 12);

        assertThat(input.leaves())
                .as("Kavya Pillai's February leave is APPROVED")
                .anyMatch(l -> l.employeeId() == 23
                        && l.from().equals(from) && l.to().equals(to));
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 23
                        && !c.day().isBefore(from) && !c.day().isAfter(to))
                .allMatch(c -> c.status() == DayStatus.LEAVE);
    }

    @Test
    void thePipelinePersistsOneRowPerEmployeePerDayAndCoverageMatchesTheScore() {
        PipelineResult result = pipeline.generateAndPersist(MARCH_2026, SEED);
        PersistedRoster persisted = result.persisted();
        long rosterId = persisted.rosterId();

        assertThat(persisted.dayRows()).isEqualTo(MARCH_ROSTER_DAYS);
        assertThat(rosterDays.countByRosterId(rosterId)).isEqualTo(MARCH_ROSTER_DAYS);
        assertThat(persisted.coverageRows())
                .as("61 brand-processes x 31 days, minus closed days and holidays")
                .isEqualTo(1690);
        assertThat(coverage.countByRosterId(rosterId)).isEqualTo(1690);

        List<RosterCoverage> rows = coverage.findByRosterIdOrderByDayAscBrandProcessIdAsc(rosterId);
        int deficit = rows.stream().mapToInt(RosterCoverage::deficit).sum();
        assertThat(deficit)
                .as("sum of required minus covered must equal the engine's uncovered score")
                .isEqualTo(result.plan().score().uncovered());
        assertThat(result.plan().score().uncovered())
                .as("the real dataset has genuine gaps, not a perfect roster")
                .isPositive();
        assertThat(result.plan().feasibility().gapLowerBound())
                .as("the feasibility gap is a floor, so it can never exceed what is actually uncovered")
                .isLessThanOrEqualTo(result.plan().score().uncovered());
        assertThat(persisted.uncoveredPersonDays()).isEqualTo(deficit);

        assertThat(rosterDays.countByRosterIdAndStatus(rosterId, "WORKING"))
                .isEqualTo(result.plan().daysWith(DayStatus.WORKING));
        assertThat(rosterDays.countByRosterIdAndStatus(rosterId, "WEEKLY_OFF"))
                .isEqualTo(result.plan().daysWith(DayStatus.WEEKLY_OFF));
        assertThat(rosterDays.countByRosterIdAndStatus(rosterId, "LEAVE"))
                .isZero();

        Integer invariantViolations = jdbc.queryForObject("""
                select count(*) from roster_day
                where roster_id = ?
                  and ((status = 'WORKING' and brand_id is null)
                    or (status <> 'WORKING' and brand_id is not null))
                """, Integer.class, rosterId);
        assertThat(invariantViolations).isZero();

        Roster roster = rosters.findById(rosterId).orElseThrow();
        assertThat(roster.getRosterMonth()).isEqualTo("2026-03");
        assertThat(roster.getVersion()).isEqualTo(1);
        assertThat(roster.getStatus()).isEqualTo("DRAFT");
        assertThat(roster.getScore()).isEqualTo(result.plan().score().total());
        assertThat(roster.getGapLowerBound())
                .isEqualTo(result.plan().feasibility().gapLowerBound());
        assertThat(roster.getConfigHash()).hasSize(64);
        assertThat(roster.getSeed()).isEqualTo(SEED);
    }

    @Test
    void theSameSeedProducesTheSameRoster() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);

        RosterPlan first = new RosterGenerator().generate(input);
        RosterPlan second = new RosterGenerator().generate(input);

        assertThat(second.cells()).isEqualTo(first.cells());
        assertThat(second.score()).isEqualTo(first.score());
    }

    @Test
    void manishOverAllocationSurfacesAsStructuralWarnings() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);

        int allocation = input.assignments().stream()
                .filter(a -> a.employeeId() == 24)
                .mapToInt(EngineInput.AssignmentDef::allocationPct)
                .sum();
        assertThat(allocation)
                .as("Manish Tiwari is seeded at 100% + 20%")
                .isEqualTo(120);

        RosterPlan plan = new RosterGenerator().generate(input);
        assertThat(plan.feasibility().warnings())
                .as("a 20% share cannot cover a one-person weekday process")
                .anyMatch(w -> w.contains("Brand-process 42"));
        assertThat(plan.feasibility().warnings())
                .as("a 100% share is still below 7/6 FTE for a 365-day process")
                .anyMatch(w -> w.contains("Brand-process 39"));
    }

    @Test
    void theConfigHashIsStableAndSensitiveToTheMonth() {
        String march = ConfigHasher.hash(assembler.assemble(MARCH_2026, SEED));
        String marchAgain = ConfigHasher.hash(assembler.assemble(MARCH_2026, SEED));
        String february = ConfigHasher.hash(assembler.assemble(FEBRUARY_2026, SEED));

        assertThat(marchAgain).isEqualTo(march).hasSize(64);
        assertThat(february).isNotEqualTo(march);
    }
}
```

