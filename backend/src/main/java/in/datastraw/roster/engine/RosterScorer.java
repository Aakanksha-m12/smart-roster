package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Scores a candidate roster against the same weights the generator optimises, so
 * "why this roster?" can be answered by showing the seven components instead of a
 * single opaque number.
 *
 * Coverage is counted per process but credited per brand-day: a working brand covers
 * every open process of that brand the employee is assigned to, so one person on a
 * three-process brand removes three deficits, not one.
 *
 * Hard constraints (leave, blocks, one brand per employee per day) are enforced by
 * construction in RosterState, so they are not weighted here: an illegal roster can
 * never be built, rather than merely being expensive.
 */
public final class RosterScorer {

    public record Score(
            long total,
            int uncovered,
            int underMin,
            int consecutive,
            int restGap,
            int preferenceMiss,
            int weekendImbalance,
            int offSpread) {
    }

    private final EngineInput input;
    private final DemandGrid grid;
    private final FeasibilityChecker checker;

    public RosterScorer(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.checker = new FeasibilityChecker(input, grid);
    }

    public Score score(RosterState state) {
        List<EngineInput.BrandProcessDef> bps = grid.brandProcesses();
        Map<Long, Integer> bpIndex = new HashMap<>();
        for (int i = 0; i < bps.size(); i++) {
            bpIndex.put(bps.get(i).id(), i);
        }

        int[][] covered = new int[bps.size()][state.dayCount()];
        int[] weekend = new int[state.employeeCount()];
        int[] offs = new int[state.employeeCount()];
        int[] longestRun = new int[state.employeeCount()];
        int[] extraRun = new int[state.employeeCount()];
        int[] prefMiss = new int[state.employeeCount()];

        for (int e = 0; e < state.employeeCount(); e++) {
            long employeeId = state.employeeId(e);
            int run = 0;
            for (int d = 0; d < state.dayCount(); d++) {
                long brandId = state.brandAt(e, d);
                LocalDate day = state.day(d);
                if (brandId != 0) {
                    for (long bp : grid.openAssignedProcesses(employeeId, brandId, day)) {
                        Integer idx = bpIndex.get(bp);
                        if (idx != null) {
                            covered[idx][d]++;
                        }
                    }
                    if (RosterState.isWeekend(day)) {
                        weekend[e]++;
                    }
                    run++;
                    longestRun[e] = Math.max(longestRun[e], run);
                } else {
                    if (run > 6) {
                        extraRun[e] += run - 6;
                    }
                    run = 0;
                    if (state.isWeeklyOff(e, d) && !state.isBlocked(e, d)) {
                        offs[e]++;
                        if (!state.employee(e).preferredOffDays().contains(day.getDayOfWeek())) {
                            prefMiss[e]++;
                        }
                    }
                }
            }
            if (run > 6) {
                extraRun[e] += run - 6;
            }
        }

        int uncovered = 0;
        int underMin = 0;
        for (int i = 0; i < bps.size(); i++) {
            for (int d = 0; d < state.dayCount(); d++) {
                int required = grid.required(bps.get(i).id(), state.day(d));
                if (required == 0) {
                    continue;
                }
                int deficit = required - covered[i][d];
                if (deficit > 0) {
                    uncovered += deficit;
                    underMin++;
                }
            }
        }

        int consecutive = 0;
        int restGap = 0;
        int preferenceMiss = 0;
        int offSpread = 0;
        for (int e = 0; e < state.employeeCount(); e++) {
            if (longestRun[e] > 6) {
                consecutive++;
            }
            restGap += extraRun[e];
            preferenceMiss += prefMiss[e];
            int target = checker.forcedOffs(state.employee(e), state.days());
            offSpread += Math.abs(offs[e] - target);
        }

        int maxWeekend = 0;
        int minWeekend = state.employeeCount() == 0 ? 0 : Integer.MAX_VALUE;
        for (int e = 0; e < state.employeeCount(); e++) {
            maxWeekend = Math.max(maxWeekend, weekend[e]);
            minWeekend = Math.min(minWeekend, weekend[e]);
        }
        int weekendImbalance = state.employeeCount() == 0 ? 0 : maxWeekend - minWeekend;

        EngineInput.ScoringWeights w = input.weights();
        long total = (long) w.uncovered() * uncovered
                + (long) w.underMin() * underMin
                + (long) w.consecutive() * consecutive
                + (long) w.restGap() * restGap
                + (long) w.preferenceMiss() * preferenceMiss
                + (long) w.weekendImbalance() * weekendImbalance
                + (long) w.offSpread() * offSpread;

        return new Score(total, uncovered, underMin, consecutive, restGap,
                preferenceMiss, weekendImbalance, offSpread);
    }
}
