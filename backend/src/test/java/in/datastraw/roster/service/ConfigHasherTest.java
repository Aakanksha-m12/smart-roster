package in.datastraw.roster.service;

import static org.assertj.core.api.Assertions.assertThat;

import in.datastraw.roster.engine.EngineInput;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConfigHasherTest {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);
    private static final int MASK_ALL = 127;

    @Test
    void aDifferentCarriedRunProducesADifferentHash() {
        assertThat(ConfigHasher.hash(input(Map.of(1L, 6))))
                .as("the carried run changes the plan, so it must change the fingerprint")
                .isNotEqualTo(ConfigHasher.hash(input(Map.of())));
    }

    @Test
    void theSameCarriedRunProducesTheSameHash() {
        assertThat(ConfigHasher.hash(input(Map.of(1L, 3))))
                .isEqualTo(ConfigHasher.hash(input(Map.of(1L, 3))));
    }

    private static EngineInput input(Map<Long, Integer> carry) {
        return new EngineInput(
                MARCH_2026,
                List.of(new EngineInput.BrandProcessDef(10, 1, 1, MASK_ALL, true, 1, 10)),
                List.of(new EngineInput.EmployeeDef(1, "Employee 1", 1,
                        EngineInput.WeeklyOffRule.ROLLING_7, 1, Set.of(DayOfWeek.SUNDAY), true)),
                List.of(new EngineInput.AssignmentDef(1, 10, 100, true,
                        LocalDate.of(2026, 1, 1), null)),
                List.of(), List.of(), List.of(), List.of(),
                EngineInput.ScoringWeights.defaults(), 1L, carry);
    }
}
