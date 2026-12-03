package in.datastraw.roster.service;

import static org.assertj.core.api.Assertions.assertThat;

import in.datastraw.roster.domain.RosterCoverage;
import in.datastraw.roster.web.dto.RosterDtos.CoverageSummary;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The headline must never claim more than 100% coverage while a gap exists.
 *
 * A person can credit several processes of the same brand-day, so a single row may be
 * over-covered. Summing that raw number lets one overstaffed process hide a gap in
 * another; the summary caps each row at its requirement instead.
 */
class RosterQueryServiceTest {

    private final RosterQueryService service =
            new RosterQueryService(null, null, null, null, null, null);

    @Test
    void overstaffingOneProcessCannotOffsetAGapInAnother() {
        RosterCoverage over = new RosterCoverage(
                1L, 10L, LocalDate.of(2026, 3, 2), 2, 5);
        RosterCoverage under = new RosterCoverage(
                1L, 11L, LocalDate.of(2026, 3, 2), 3, 1);

        CoverageSummary summary = service.summarise(List.of(over, under));

        assertThat(summary.required()).isEqualTo(5);
        assertThat(summary.covered()).isEqualTo(3);
        assertThat(summary.deficit()).isEqualTo(2);
        assertThat(summary.covered() + summary.deficit()).isEqualTo(summary.required());
    }
}
