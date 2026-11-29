package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * The engine's output: one cell per employee per day. A null brandId means the
 * employee is off that day, whether for a weekly off, approved leave or a block.
 */
public record RosterPlan(
        YearMonth month,
        List<Cell> cells,
        RosterScorer.Score score,
        FeasibilityChecker.Result feasibility) {

    public RosterPlan {
        cells = List.copyOf(cells);
    }

    public record Cell(long employeeId, LocalDate day, Long brandId) {
        public boolean off() {
            return brandId == null;
        }
    }

    public long offDays(long employeeId) {
        return cells.stream().filter(c -> c.employeeId() == employeeId && c.off()).count();
    }
}
