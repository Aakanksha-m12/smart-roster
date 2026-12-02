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
import java.util.Map;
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
                .as("brand-day crediting covers all three processes at once")
                .isEqualTo(plan.score().uncovered())
                .isLessThan(20);
        assertThat(conflicts)
                .filteredOn(c -> c.type() == ConflictType.UNCOVERED_SLOT)
                .allMatch(Conflict::isBlocker);
    }

    @Test
    void partialCoverageIsUnderMinAndStillABlocker() {
        EngineInput input = twoPeopleOnOneProcess();
        RosterPlan plan = new RosterGenerator().generate(input);

        List<Conflict> conflicts = validate(input, plan);

        assertThat(conflicts)
                .filteredOn(c -> c.type() == ConflictType.UNDER_MIN_HEADCOUNT)
                .isNotEmpty()
                .allMatch(Conflict::isBlocker);
        assertThat(conflicts.stream()
                .filter(c -> c.type() == ConflictType.UNCOVERED_SLOT
                        || c.type() == ConflictType.UNDER_MIN_HEADCOUNT)
                .mapToInt(Conflict::count)
                .sum())
                .isEqualTo(8);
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
                    assertThat(c.message()).contains("Employee 1");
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
    void aFreeBackupIsRankedAheadOfOneWhoWouldNeedToSwapAnOff() {
        LocalDate gap = LocalDate.of(2026, 3, 3);
        EngineInput input = threeOwnersOfAProcessNeedingTwo();
        List<RosterPlan.Cell> cells = List.of(
                new RosterPlan.Cell(1, gap, 20L, DayStatus.WORKING),
                new RosterPlan.Cell(2, gap, null, DayStatus.WEEKLY_OFF),
                new RosterPlan.Cell(3, gap, null, DayStatus.NOT_SCHEDULED));

        Conflict uncovered = validate(input, cells).stream()
                .filter(c -> gap.equals(c.day()) && c.brandProcessId() != null && c.brandProcessId() == 20L)
                .filter(c -> c.type() == ConflictType.UNCOVERED_SLOT
                        || c.type() == ConflictType.UNDER_MIN_HEADCOUNT)
                .findFirst()
                .orElseThrow();

        assertThat(uncovered.suggestion())
                .as("Employee 3 is free, Employee 2 would need a weekly-off swap")
                .isEqualTo("Cover with Employee 3");
    }

    @Test
    void aRestingBackupIsOfferedAsASwapNotAsFree() {
        LocalDate gap = LocalDate.of(2026, 3, 3);
        EngineInput input = twoOwnersOfAProcessNeedingTwo();
        List<RosterPlan.Cell> cells = List.of(
                new RosterPlan.Cell(1, gap, 20L, DayStatus.WORKING),
                new RosterPlan.Cell(2, gap, null, DayStatus.WEEKLY_OFF));

        Conflict uncovered = validate(input, cells).stream()
                .filter(c -> gap.equals(c.day()) && c.brandProcessId() != null && c.brandProcessId() == 20L)
                .filter(c -> c.type() == ConflictType.UNCOVERED_SLOT
                        || c.type() == ConflictType.UNDER_MIN_HEADCOUNT)
                .findFirst()
                .orElseThrow();

        assertThat(uncovered.suggestion())
                .isEqualTo("Cover with Employee 2 (on weekly off - needs a swap)");
    }

    @Test
    void aRunCarriedFromThePreviousMonthIsCounted() {
        EngineInput input = withCarry(aurelia(List.of()), Map.of(1L, 1));
        LocalDate first = LocalDate.of(2026, 3, 1);
        List<RosterPlan.Cell> cells = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            cells.add(new RosterPlan.Cell(1, first.plusDays(i), 1L, DayStatus.WORKING));
        }
        cells.add(new RosterPlan.Cell(1, first.plusDays(6), null, DayStatus.WEEKLY_OFF));

        assertThat(validate(input, cells))
                .filteredOn(c -> c.type() == ConflictType.CONSECUTIVE_DAYS)
                .singleElement()
                .satisfies(c -> {
                    assertThat(c.message()).contains("7");
                    assertThat(c.severity()).isEqualTo(Severity.BLOCKER);
                });
    }

    // ---------- fixtures ----------

    private static EngineInput withCarry(EngineInput base, Map<Long, Integer> carry) {
        return new EngineInput(
                base.month(), base.brandProcesses(), base.employees(), base.assignments(),
                base.leaves(), base.holidays(), base.overrides(), base.blocks(),
                base.weights(), base.seed(), carry);
    }

    private static List<Conflict> validate(EngineInput input, RosterPlan plan) {
        return new RosterValidator(input, new DemandGrid(input)).validate(plan);
    }

    private static List<Conflict> validate(EngineInput input, List<RosterPlan.Cell> cells) {
        return new RosterValidator(input, new DemandGrid(input)).validate(cells);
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

    private static EngineInput threeOwnersOfAProcessNeedingTwo() {
        return new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(20, 50, 1, MASK_ALL, true, 2, 10)),
                List.of(
                        employee(1, "Employee 1", Set.of(DayOfWeek.SUNDAY)),
                        employee(2, "Employee 2", Set.of(DayOfWeek.MONDAY)),
                        employee(3, "Employee 3", Set.of(DayOfWeek.TUESDAY))),
                List.of(assignment(1, 20), assignment(2, 20), assignment(3, 20)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 11L);
    }

    private static EngineInput twoOwnersOfAProcessNeedingTwo() {
        return new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(20, 50, 1, MASK_ALL, true, 2, 10)),
                List.of(
                        employee(1, "Employee 1", Set.of(DayOfWeek.SUNDAY)),
                        employee(2, "Employee 2", Set.of(DayOfWeek.MONDAY))),
                List.of(assignment(1, 20), assignment(2, 20)),
                List.of(), List.of(), List.of(), List.of(),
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
