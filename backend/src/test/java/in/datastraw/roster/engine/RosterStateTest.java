package in.datastraw.roster.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RosterStateTest {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);
    private static final int MASK_ALL = 127;

    @Test
    void aCarriedRunContinuesIntoTheFirstDayOfTheMonth() {
        RosterState state = stateWithCarry(6);

        state.setBrand(0, 0, 10);

        assertThat(state.streakBefore(0, 0)).isEqualTo(6);
        assertThat(state.longestRun(0))
                .as("six carried days plus the first day worked is a seven-day run")
                .isEqualTo(7);
    }

    @Test
    void aDayOffAtTheStartOfTheMonthBreaksTheCarriedRun() {
        RosterState state = stateWithCarry(6);

        state.setBrand(0, 1, 10);

        assertThat(state.streakBefore(0, 1)).isZero();
        assertThat(state.longestRun(0))
                .as("the carried run ended on the boundary, so it is still only six days")
                .isEqualTo(6);
    }

    @Test
    void withoutACarryTheMonthStartsAtZero() {
        RosterState state = stateWithCarry(0);

        state.setBrand(0, 0, 10);

        assertThat(state.streakBefore(0, 0)).isZero();
        assertThat(state.longestRun(0)).isEqualTo(1);
    }

    private static RosterState stateWithCarry(int carry) {
        EngineInput input = new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(new EngineInput.EmployeeDef(1, "Employee 1", 1,
                        EngineInput.WeeklyOffRule.ROLLING_7, 1, Set.of(DayOfWeek.SUNDAY), true)),
                List.of(new EngineInput.AssignmentDef(1, 10, 100, true,
                        LocalDate.of(2026, 1, 1), null)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 1L,
                Map.of(1L, carry));
        return RosterState.create(input, new DemandGrid(input));
    }
}
