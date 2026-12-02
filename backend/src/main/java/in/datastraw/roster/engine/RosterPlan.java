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

    public record Cell(long employeeId, LocalDate day, Long brandProcessId, DayStatus status,
            boolean relief) {

        public Cell {
            if (status == null) {
                throw new IllegalArgumentException("status is required");
            }
            if ((status == DayStatus.WORKING) != (brandProcessId != null)) {
                throw new IllegalArgumentException(
                        "WORKING requires a brand-process, and only WORKING may carry one: employee "
                                + employeeId + " on " + day + " is " + status);
            }
            if (relief && status != DayStatus.WORKING) {
                throw new IllegalArgumentException("only a working day can be relief");
            }
        }

        /** Backwards-compatible constructor for a cell that is not relief cover. */
        public Cell(long employeeId, LocalDate day, Long brandProcessId, DayStatus status) {
            this(employeeId, day, brandProcessId, status, false);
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
