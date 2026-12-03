package in.datastraw.roster.service;

import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.CoverageCounter;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The one place that refreshes persisted coverage after a write.
 *
 * Coverage is rebuilt from the roster cells and the CURRENT demand, not patched in
 * place. The old implementation only ran {@code update ... set covered}, so a row for a
 * process that had been closed or deactivated kept its old required count, a brand that
 * bought a new process never got a row, and an obsolete row kept showing a deficit
 * forever. That is exactly why the dashboard could say "required 11, covered 9" while
 * the real plan covered 11.
 *
 * A rebuild is delete-and-insert inside the caller's transaction. A month has roughly
 * 1,900 coverage rows, so this is cheap and always consistent.
 */
@Service
public class CoverageService {

    private static final String INSERT_SQL = """
            INSERT INTO roster_coverage
                (roster_id, brand_process_id, day, required_headcount, covered)
            VALUES (?, ?, ?, ?, ?)
            """;

    private final EngineInputAssembler assembler;
    private final RosterRepository rosters;
    private final RosterDayRepository rosterDays;
    private final JdbcTemplate jdbc;

    public CoverageService(EngineInputAssembler assembler, RosterRepository rosters,
            RosterDayRepository rosterDays, JdbcTemplate jdbc) {
        this.assembler = assembler;
        this.rosters = rosters;
        this.rosterDays = rosterDays;
        this.jdbc = jdbc;
    }

    /** Recompute one day. The brand set is accepted for callers, but a day is small. */
    public void recomputeDay(long rosterId, LocalDate day, Set<Long> brandIds) {
        recompute(rosterId, day);
    }

    /** Recompute every coverage row of a roster, used after a bulk repair. */
    public void recomputeAll(long rosterId) {
        recompute(rosterId, null);
    }

    private void recompute(long rosterId, LocalDate onlyDay) {
        Roster roster = rosters.findById(rosterId)
                .orElseThrow(() -> new IllegalStateException("Roster " + rosterId + " does not exist"));
        YearMonth month = YearMonth.parse(roster.getRosterMonth());
        EngineInput input = assembler.assemble(month, roster.getSeed());
        DemandGrid grid = new DemandGrid(input);

        List<RosterPlan.Cell> cells = new ArrayList<>();
        for (RosterDay row : rosterDays
                .findByRosterIdOrderByEmployeeIdAscDayAsc(rosterId)) {
            if (onlyDay != null && !onlyDay.equals(row.getDay())) {
                continue;
            }
            DayStatus status = status(row.getStatus());
            if (status == null) {
                continue;
            }
            cells.add(new RosterPlan.Cell(row.getEmployeeId(), row.getDay(),
                    row.getBrandProcessId(), status, Boolean.TRUE.equals(row.getRelief())));
        }

        Map<Long, Map<LocalDate, Integer>> covered =
                CoverageCounter.count(input, grid, cells);

        /*
         * Delete first so a row that no longer has demand disappears instead of lingering
         * with a stale required_headcount. On a single-day refresh only that day is
         * replaced, so the rest of the month is untouched.
         */
        if (onlyDay == null) {
            jdbc.update("delete from roster_coverage where roster_id = ?", rosterId);
        } else {
            jdbc.update("delete from roster_coverage where roster_id = ? and day = ?",
                    rosterId, Date.valueOf(onlyDay));
        }

        List<LocalDate> days = onlyDay != null ? List.of(onlyDay) : grid.days();
        List<Object[]> rows = new ArrayList<>();
        for (LocalDate day : days) {
            for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
                int required = grid.required(bp.id(), day);
                if (required <= 0) {
                    continue;
                }
                rows.add(new Object[] {
                        rosterId,
                        bp.id(),
                        Date.valueOf(day),
                        required,
                        CoverageCounter.covered(covered, bp.id(), day)
                });
            }
        }
        if (!rows.isEmpty()) {
            jdbc.batchUpdate(INSERT_SQL, rows);
        }
    }

    private static DayStatus status(String value) {
        if (value == null) {
            return null;
        }
        try {
            return DayStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
