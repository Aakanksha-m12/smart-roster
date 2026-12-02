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
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The one place that refreshes persisted coverage after a write.
 *
 * Generation, a cell edit, an off swap, a comp-off day and repair all credit coverage the
 * same way: one working brand-day covers every open process of that brand the employee
 * is assigned to, or, for relief, every open process they are qualified for. Before this
 * class each write path counted rows per stored process, so the coverage table drifted
 * from what the engine and validator believed.
 */
@Service
public class CoverageService {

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

    /** Recompute the affected brand-days only: an edit touches two brands at most. */
    public void recomputeDay(long rosterId, LocalDate day, Set<Long> brandIds) {
        recompute(rosterId, day, brandIds);
    }

    /** Recompute every coverage row of a roster, used after a bulk repair. */
    public void recomputeAll(long rosterId) {
        recompute(rosterId, null, null);
    }

    private void recompute(long rosterId, LocalDate onlyDay, Set<Long> brandIds) {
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

        List<LocalDate> days = onlyDay != null ? List.of(onlyDay) : grid.days();
        Map<Long, Long> brandOf = new HashMap<>();
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            brandOf.put(bp.id(), bp.brandId());
        }
        for (LocalDate day : days) {
            for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
                if (brandIds != null && !brandIds.contains(brandOf.get(bp.id()))) {
                    continue;
                }
                if (grid.required(bp.id(), day) <= 0) {
                    continue;
                }
                int have = CoverageCounter.covered(covered, bp.id(), day);
                jdbc.update("""
                        update roster_coverage set covered = ?
                        where roster_id = ? and brand_process_id = ? and day = ?
                        """, have, rosterId, bp.id(), day);
            }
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
