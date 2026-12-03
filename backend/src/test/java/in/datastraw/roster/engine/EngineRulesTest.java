package in.datastraw.roster.engine;

import static org.assertj.core.api.Assertions.assertThat;

import in.datastraw.roster.validation.Conflict;
import in.datastraw.roster.validation.ConflictType;
import in.datastraw.roster.validation.RosterValidator;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Focused regression tests for the rules a reviewer is most likely to probe:
 * the weekend off cap, the ISO-week boundary at week 52/53, SHADOW not counting as
 * cover, and a FIXED weekly off surviving generation.
 */
class EngineRulesTest {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);
    private static final int MASK_ALL = 127;

    @Test
    void weekendCapIsLowerThanTheWeekdayCap() {
        OffCaps caps = OffCaps.defaults();

        assertThat(caps.companyLimit(10, DayOfWeek.MONDAY)).isEqualTo(3);
        assertThat(caps.companyLimit(10, DayOfWeek.SATURDAY)).isEqualTo(2);
        assertThat(caps.companyLimit(10, DayOfWeek.SUNDAY)).isEqualTo(2);
        assertThat(caps.podLimit(10, DayOfWeek.FRIDAY)).isEqualTo(3);
        assertThat(caps.podLimit(10, DayOfWeek.SUNDAY)).isEqualTo(2);
    }

    @Test
    void isoWeekBoundaryHandlesWeek53() {
        assertThat(RestRules.isoWeekKey(LocalDate.of(2026, 12, 27))).isEqualTo("2026-52");
        assertThat(RestRules.isoWeekKey(LocalDate.of(2026, 12, 28))).isEqualTo("2026-53");
        assertThat(RestRules.isoWeekKey(LocalDate.of(2026, 12, 31))).isEqualTo("2026-53");
        assertThat(RestRules.isoWeekKey(LocalDate.of(2027, 1, 4))).isEqualTo("2027-1");
    }

    @Test
    void shadowEligibilityDoesNotCountAsCover() {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(employee(1), employee(2)),
                List.of(),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 7L,
                java.util.Map.of(), OffCaps.defaults(), java.util.Map.of(),
                List.of(new EngineInput.EligibilityDef(1, 1, "SHADOW"),
                        new EngineInput.EligibilityDef(2, 1, "TRAINED")));

        AssignmentIndex index = new AssignmentIndex(input);

        assertThat(index.eligibleForProcess(1, 1)).isFalse();
        assertThat(index.shadowOnlyForProcess(1, 1)).isTrue();
        assertThat(index.eligibilityLevel(1, 1)).isEqualTo("SHADOW");
        assertThat(index.eligibleForProcess(2, 1)).isTrue();
        assertThat(index.eligibilityLevel(2, 1)).isEqualTo("TRAINED");
    }

    @Test
    void aShadowObserverDoesNotTurnASoleOwnerIntoTwo() {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(employee(1)),
                List.of(new EngineInput.AssignmentDef(1, 10, 100, true,
                        LocalDate.of(2026, 1, 1), null)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 8L,
                java.util.Map.of(), OffCaps.defaults(), java.util.Map.of(),
                List.of(new EngineInput.EligibilityDef(2, 1, "SHADOW")));

        AssignmentIndex index = new AssignmentIndex(input);
        DemandGrid grid = new DemandGrid(input);

        assertThat(index.isSoleOwner(10, 1, grid)).isTrue();
    }

    @Test
    void aFixedWeeklyOffStaysOnItsDayAndIsNotABlocker() {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(1, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(new EngineInput.EmployeeDef(1, "Fixed Sunday", 1,
                        EngineInput.WeeklyOffRule.ROLLING_7, 1,
                        Set.of(DayOfWeek.SUNDAY), EngineInput.OffPreference.FIXED)),
                List.of(new EngineInput.AssignmentDef(1, 1, 100, true,
                        LocalDate.of(2026, 1, 1), null)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 9L);

        RosterPlan plan = new RosterGenerator().generate(input);
        List<Conflict> conflicts = new RosterValidator(input, new DemandGrid(input)).validate(plan);

        assertThat(plan.cells())
                .filteredOn(c -> c.status() == DayStatus.WEEKLY_OFF)
                .isNotEmpty()
                .allMatch(c -> c.day().getDayOfWeek() == DayOfWeek.SUNDAY);
        assertThat(conflicts)
                .filteredOn(c -> c.type() == ConflictType.OFF_PREFERENCE_MISS
                        && c.severity() == in.datastraw.roster.validation.Severity.BLOCKER)
                .isEmpty();
    }

    @Test
    void extraRestDaysDoNotBreakAFixedWeeklyOff() {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(1, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(new EngineInput.EmployeeDef(1, "Fixed Saturday", 1,
                        EngineInput.WeeklyOffRule.ROLLING_7, 2,
                        Set.of(DayOfWeek.SATURDAY), EngineInput.OffPreference.FIXED)),
                List.of(new EngineInput.AssignmentDef(1, 1, 100, true,
                        LocalDate.of(2026, 1, 1), null)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 10L);

        List<RosterPlan.Cell> cells = new java.util.ArrayList<>();
        for (LocalDate day : input.days()) {
            boolean off = day.getDayOfWeek() == DayOfWeek.SATURDAY
                    || day.equals(LocalDate.of(2026, 3, 2));
            cells.add(new RosterPlan.Cell(1, day, off ? null : 1L,
                    off ? DayStatus.WEEKLY_OFF : DayStatus.WORKING, false));
        }

        List<Conflict> conflicts = new RosterValidator(input, new DemandGrid(input)).validate(cells);

        assertThat(conflicts)
                .filteredOn(c -> c.type() == ConflictType.OFF_PREFERENCE_MISS
                        && c.isBlocker())
                .isEmpty();
    }

    @Test
    void aBrandThatWorksThroughHolidaysIsNotHolidayClosedOnOrdinaryDays() {
        LocalDate holi = LocalDate.of(2026, 3, 4);
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(employee(1)),
                List.of(new EngineInput.AssignmentDef(1, 10, 100, true,
                        LocalDate.of(2026, 1, 1), null)),
                List.of(), List.of(new EngineInput.HolidayDef(holi, null)),
                List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 11L);

        DemandGrid grid = new DemandGrid(input);

        assertThat(grid.isHolidayForEmployee(1, LocalDate.of(2026, 3, 3))).isFalse();
        assertThat(grid.holidayAppliesToEmployee(1, holi)).isTrue();
        assertThat(grid.isOpen(grid.brandProcess(10), holi)).isTrue();
        assertThat(grid.isHolidayForEmployee(1, holi)).isFalse();
    }

    @Test
    void aClosedBrandIsHolidayClosedOnlyOnTheHoliday() {
        LocalDate holi = LocalDate.of(2026, 3, 4);
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 1, 1, MASK_ALL, false, 1, 10)),
                List.of(employee(1)),
                List.of(new EngineInput.AssignmentDef(1, 10, 100, true,
                        LocalDate.of(2026, 1, 1), null)),
                List.of(), List.of(new EngineInput.HolidayDef(holi, null)),
                List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 12L);

        DemandGrid grid = new DemandGrid(input);

        assertThat(grid.isHolidayForEmployee(1, holi)).isTrue();
        assertThat(grid.isHolidayForEmployee(1, LocalDate.of(2026, 3, 3))).isFalse();
        assertThat(grid.isOpen(grid.brandProcess(10), holi)).isFalse();
    }

    private static EngineInput.EmployeeDef employee(long id) {
        return new EngineInput.EmployeeDef(id, "Employee " + id, 1,
                EngineInput.WeeklyOffRule.ROLLING_7, 1, Set.of(DayOfWeek.SATURDAY), true);
    }
}
