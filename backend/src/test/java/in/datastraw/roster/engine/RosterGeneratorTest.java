package in.datastraw.roster.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RosterGeneratorTest {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);

    private static final int MASK_ALL = 127;
    private static final int MASK_MON_SAT = 63;
    private static final int MASK_MON_FRI = 31;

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
                .allMatch(c -> c.off());
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 1)
                .filteredOn(c -> !c.day().isBefore(from) && !c.day().isAfter(to))
                .allMatch(c -> c.status() == DayStatus.LEAVE);

        assertThat(plan.offDays(1))
                .as("three leave days plus three forced weekly offs: leave splits a rest stretch")
                .isEqualTo(6);
    }

    @Test
    void weeklyOffsAreExactlyTheForcedNumberAndTheRestRuleHolds() {
        RosterPlan plan = new RosterGenerator().generate(aurelia(List.of()));

        assertThat(plan.daysWith(DayStatus.WEEKLY_OFF))
                .as("31 schedulable days need floor(31/7) = 4 offs, not ceil = 5")
                .isEqualTo(4);
        assertThat(plan.score().consecutive()).isZero();
        assertThat(plan.score().restGap()).isZero();
    }

    @Test
    void aSingleProcessLeavesExactlyThePredictedGap() {
        RosterPlan plan = new RosterGenerator().generate(twoPeopleOnOneProcess());

        assertThat(plan.score().uncovered())
                .as("62 required slots minus two people working 27 days each")
                .isEqualTo(8);
        assertThat(plan.feasibility().gapLowerBound()).isEqualTo(8);
        assertThat(plan.score().uncovered())
                .as("with one process there is no sharing, so greedy reaches the bound")
                .isEqualTo(plan.feasibility().gapLowerBound());
    }

    @Test
    void aSharedEmployeeCoversEveryProcessOfTheBrand() {
        EngineInput input = aurelia(List.of());
        DemandGrid grid = new DemandGrid(input);
        RosterPlan plan = new RosterGenerator().generate(input);

        assertThat(plan.score().uncovered())
                .as("one brand-day credits CS, ACC and NDR at once; the old model reported 60")
                .isLessThan(20);

        LocalDate sample = plan.cells().stream()
                .filter(c -> c.employeeId() == 1 && c.status() == DayStatus.WORKING)
                .map(RosterPlan.Cell::day)
                .filter(d -> grid.required(1, d) > 0
                        && grid.required(2, d) > 0
                        && grid.required(3, d) > 0)
                .findFirst()
                .orElseThrow();

        Map<Long, Integer> covered = new HashMap<>();
        for (RosterPlan.Cell cell : plan.cells()) {
            if (cell.status() == DayStatus.WORKING && cell.day().equals(sample)) {
                Long brand = grid.brandOf(cell.brandProcessId());
                for (long bp : grid.openAssignedProcesses(cell.employeeId(), brand, cell.day())) {
                    covered.merge(bp, 1, Integer::sum);
                }
            }
        }
        assertThat(covered.getOrDefault(1L, 0)).isGreaterThanOrEqualTo(grid.required(1, sample));
        assertThat(covered.getOrDefault(2L, 0)).isGreaterThanOrEqualTo(grid.required(2, sample));
        assertThat(covered.getOrDefault(3L, 0)).isGreaterThanOrEqualTo(grid.required(3, sample));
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
                .as("31 days, three weekly offs and three leave days")
                .isEqualTo(25);
    }

    @Test
    void aHolidayThatClosesEveryProcessIsAPublicHolidayNotAnOff() {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(30, 40, 1, MASK_MON_FRI, false, 1, 10)),
                List.of(employee(1, Set.of(DayOfWeek.SATURDAY))),
                List.of(assignment(1, 30)),
                List.of(),
                List.of(new EngineInput.HolidayDef(LocalDate.of(2026, 3, 4), null)),
                List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 99L);

        RosterPlan plan = new RosterGenerator().generate(input);

        assertThat(plan.cells())
                .filteredOn(c -> c.day().equals(LocalDate.of(2026, 3, 4)))
                .singleElement()
                .satisfies(c -> assertThat(c.status()).isEqualTo(DayStatus.PUBLIC_HOLIDAY));
        assertThat(plan.daysWith(DayStatus.PUBLIC_HOLIDAY)).isGreaterThanOrEqualTo(1);
    }

    @Test
    void aCarriedSixDayRunForcesTheFirstDayOff() {
        EngineInput input = withCarry(aurelia(List.of()), Map.of(1L, 6));

        RosterPlan plan = new RosterGenerator().generate(input);

        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 1
                        && c.day().equals(LocalDate.of(2026, 3, 1)))
                .singleElement()
                .satisfies(c -> assertThat(c.status()).isEqualTo(DayStatus.WEEKLY_OFF));
        assertThat(plan.daysWith(DayStatus.WEEKLY_OFF))
                .as("floor((6 + 31) / 7) = 5 offs once the carried run is counted")
                .isEqualTo(5);
        assertThat(plan.score().consecutive()).isZero();
        assertThat(plan.score().restGap()).isZero();
    }

    @Test
    void oneOffPerIsoWeekSurvivesLocalSearch() {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(1, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(new EngineInput.EmployeeDef(1, "Weekly", 1,
                        EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK, 1,
                        Set.of(DayOfWeek.SATURDAY), true)),
                List.of(assignment(1, 1)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 31L);

        RosterPlan plan = new RosterGenerator().generate(input);
        Map<LocalDate, DayStatus> byDay = new HashMap<>();
        for (RosterPlan.Cell cell : plan.cells()) {
            byDay.put(cell.day(), cell.status());
        }

        // Fully inside March, so the ISO-week rule has no boundary excuse.
        for (LocalDate weekStart = LocalDate.of(2026, 3, 2);
                !weekStart.isAfter(LocalDate.of(2026, 3, 23));
                weekStart = weekStart.plusWeeks(1)) {
            boolean hasOff = false;
            for (int offset = 0; offset < 7; offset++) {
                DayStatus status = byDay.get(weekStart.plusDays(offset));
                if (status == DayStatus.WEEKLY_OFF || status == DayStatus.CLOSED) {
                    hasOff = true;
                }
            }
            assertThat(hasOff)
                    .as("ISO week starting %s contains a rest day", weekStart)
                    .isTrue();
        }
        assertThat(plan.score().consecutive()).isZero();
        assertThat(plan.score().restGap()).isZero();
    }

    @Test
    void localSearchKeepsEveryCellLegalAcrossSeeds() {
        for (long seed : new long[] {2L, 7L, 11L, 19L, 23L}) {
            EngineInput input = new EngineInput(
                    MARCH_2026,
                    aurelia(List.of()).brandProcesses(),
                    aurelia(List.of()).employees(),
                    aurelia(List.of()).assignments(),
                    List.of(),
                    aurelia(List.of()).holidays(),
                    List.of(), List.of(),
                    EngineInput.ScoringWeights.defaults(), seed);
            RosterPlan plan = new RosterGenerator().generate(input);

            assertThat(plan.score().consecutive())
                    .as("seed %s keeps the six-day rest rule", seed)
                    .isZero();
            assertThat(plan.score().restGap())
                    .as("seed %s gives every person their off entitlement", seed)
                    .isZero();
            assertThat(plan.cells())
                    .allMatch(c -> (c.status() == DayStatus.WORKING) == (c.brandProcessId() != null));
            assertThat(plan.cells())
                    .filteredOn(c -> c.status() == DayStatus.WORKING)
                    .allMatch(c -> c.brandProcessId() >= 1 && c.brandProcessId() <= 3);
        }
    }

    // ---------- fixtures ----------

    private static EngineInput withCarry(EngineInput base, Map<Long, Integer> carry) {
        return new EngineInput(
                base.month(), base.brandProcesses(), base.employees(), base.assignments(),
                base.leaves(), base.holidays(), base.overrides(), base.blocks(),
                base.weights(), base.seed(), carry);
    }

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
