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
