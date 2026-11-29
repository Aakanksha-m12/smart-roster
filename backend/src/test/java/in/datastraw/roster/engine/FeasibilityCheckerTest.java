package in.datastraw.roster.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FeasibilityCheckerTest {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);

    private static final int MASK_ALL = 127;
    private static final int MASK_MON_SAT = 63;

    @Test
    void soleOwnerOfAnAlwaysOpenProcessCannotCoverFiveSundays() {
        FeasibilityChecker.Result r = check(aurelia(EngineInput.WeeklyOffRule.ROLLING_7, List.of()));

        assertThat(gapOf(r, 1).gapLowerBound())
                .as("Aurelia CS is open all 31 days but Rhea can only work 26")
                .isEqualTo(5);
        assertThat(gapOf(r, 2).gapLowerBound())
                .as("ACC closes on Holi, so one gap is free")
                .isEqualTo(4);
        assertThat(gapOf(r, 3).gapLowerBound())
                .as("NDR is closed on Sundays, so the Sunday off costs nothing")
                .isZero();
        assertThat(r.gapLowerBound()).isEqualTo(9);
    }

    @Test
    void fteRatioFlagsStructuralUnderstaffingBeforeGeneration() {
        FeasibilityChecker.Result r = check(aurelia(EngineInput.WeeklyOffRule.ROLLING_7, List.of()));

        FeasibilityChecker.BpGap cs = gapOf(r, 1);
        assertThat(cs.fteRequired()).isEqualTo(1.167);
        assertThat(cs.fteAssigned()).isEqualTo(1.0);
        assertThat(cs.structurallyInfeasible()).isTrue();
        assertThat(cs.assignedPeople()).isEqualTo(1);
    }

    @Test
    void twoPeopleCannotHoldAFloorOfTwoOnAThreeHundredSixtyFiveDayProcess() {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 99, 1, MASK_ALL, true, 2, 10)),
                List.of(
                        employee(1, EngineInput.WeeklyOffRule.ROLLING_7, 1, Set.of(DayOfWeek.SUNDAY)),
                        employee(2, EngineInput.WeeklyOffRule.ROLLING_7, 1, Set.of(DayOfWeek.SATURDAY))),
                List.of(assignment(1, 10), assignment(2, 10)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 42L);

        FeasibilityChecker.Result r = check(input);

        assertThat(gapOf(r, 10).requiredSlots()).isEqualTo(62);
        assertThat(gapOf(r, 10).capacitySlots()).isEqualTo(52);
        assertThat(gapOf(r, 10).gapLowerBound())
                .as("each of the two employees must take five offs")
                .isEqualTo(10);
    }

    @Test
    void approvedLeaveReducesCapacityDayForDay() {
        EngineInput base = aurelia(EngineInput.WeeklyOffRule.ROLLING_7, List.of());
        EngineInput withLeave = new EngineInput(
                base.month(), base.brandProcesses(), base.employees(), base.assignments(),
                List.of(new EngineInput.LeaveDef(1, LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 12))),
                base.holidays(), base.overrides(), base.blocks(), base.weights(), base.seed());

        FeasibilityChecker.Result r = check(withLeave);

        assertThat(gapOf(r, 1).gapLowerBound())
                .as("three days of approved leave on top of five forced offs")
                .isEqualTo(8);
    }

    @Test
    void oneOffPerIsoWeekCountsEveryWeekTheMonthTouches() {
        FeasibilityChecker.Result rolling = check(aurelia(EngineInput.WeeklyOffRule.ROLLING_7, List.of()));
        FeasibilityChecker.Result isoWeeks = check(aurelia(EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK, List.of()));

        // March 2026 starts on a Sunday and ends on a Tuesday, so it touches ISO weeks
        // 9 through 14 - six weeks - and the rule forces six offs instead of five.
        // Over-counting offs can only under-estimate capacity, so the resulting gap is
        // still a valid lower bound: the bound degrades safely, it does not break.
        assertThat(isoWeeks.gapLowerBound())
                .as("six forced offs leave 25 working days, so CS 6 + ACC 5")
                .isEqualTo(11);
        assertThat(isoWeeks.gapLowerBound()).isGreaterThan(rolling.gapLowerBound());
    }

    // ---------- fixtures ----------

    private static FeasibilityChecker.Result check(EngineInput input) {
        return new FeasibilityChecker(input, new DemandGrid(input)).check();
    }

    private static FeasibilityChecker.BpGap gapOf(FeasibilityChecker.Result r, long brandProcessId) {
        return r.perBrandProcess().stream()
                .filter(g -> g.brandProcessId() == brandProcessId)
                .findFirst()
                .orElseThrow();
    }

    /** Aurelia Skincare: one employee covering CS (365), ACC (all but holidays) and NDR (Mon-Sat). */
    private static EngineInput aurelia(EngineInput.WeeklyOffRule rule, List<EngineInput.LeaveDef> leaves) {
        return new EngineInput(
                MARCH_2026,
                List.of(
                        new EngineInput.BrandProcessDef(1, 1, 1, MASK_ALL, true, 1, 10),
                        new EngineInput.BrandProcessDef(2, 1, 2, MASK_ALL, false, 1, 20),
                        new EngineInput.BrandProcessDef(3, 1, 3, MASK_MON_SAT, false, 1, 30)),
                List.of(employee(1, rule, 1, Set.of(DayOfWeek.SUNDAY))),
                List.of(assignment(1, 1), assignment(1, 2), assignment(1, 3)),
                leaves,
                List.of(new EngineInput.HolidayDef(LocalDate.of(2026, 3, 4), null)),
                List.of(),
                List.of(),
                EngineInput.ScoringWeights.defaults(),
                1234L);
    }

    private static EngineInput.EmployeeDef employee(
            long id, EngineInput.WeeklyOffRule rule, int offsPerWeek, Set<DayOfWeek> preferred) {
        return new EngineInput.EmployeeDef(id, "Employee " + id, 1, rule, offsPerWeek, preferred, true);
    }

    private static EngineInput.AssignmentDef assignment(long employeeId, long brandProcessId) {
        return new EngineInput.AssignmentDef(
                employeeId, brandProcessId, 100, true, LocalDate.of(2026, 1, 1), null);
    }
}
