package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The one brand-day coverage rule.
 *
 * A person works a BRAND for a day: that single brand-day credits every open process
 * of the brand they are assigned to (or, for relief, every open process they are
 * qualified for). Generation, persistence, edits, swaps, comp-off and repair all count
 * coverage here instead of the four subtly different queries the review found.
 */
public final class CoverageCounter {

    /** brandProcessId -> day -> covered headcount. */
    public static Map<Long, Map<LocalDate, Integer>> count(EngineInput input, DemandGrid grid,
            List<RosterPlan.Cell> cells) {
        AssignmentIndex assignments = new AssignmentIndex(input);
        Map<Long, Map<LocalDate, Integer>> covered = new HashMap<>();
        for (RosterPlan.Cell cell : cells) {
            if (cell.status() != DayStatus.WORKING) {
                continue;
            }
            Long brandId = grid.brandOf(cell.brandProcessId());
            if (brandId == null) {
                continue;
            }
            List<Long> credited = cell.relief()
                    ? assignments.openCoverableProcesses(cell.employeeId(), brandId, cell.day(), grid)
                    : assignments.openAssignedProcesses(cell.employeeId(), brandId, cell.day(), grid);
            for (long bp : credited) {
                covered.computeIfAbsent(bp, k -> new HashMap<>())
                        .merge(cell.day(), 1, Integer::sum);
            }
        }
        return covered;
    }

    public static int covered(Map<Long, Map<LocalDate, Integer>> covered, long brandProcessId,
            LocalDate day) {
        return covered.getOrDefault(brandProcessId, Map.of()).getOrDefault(day, 0);
    }
}
