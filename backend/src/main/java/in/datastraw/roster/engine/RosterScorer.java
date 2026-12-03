package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Scores a candidate roster against the same weights the generator optimises, so
 * "why this roster?" can be answered by showing the components instead of a single
 * opaque number.
 *
 * Coverage is credited once, by {@link CoverageCounter}, using the brand-day rule. Off
 * entitlement and preference misses come from {@link OffPolicy}; FLEXIBLE employees
 * therefore no longer produce phantom preference conflicts. The feasibility checker is
 * built once, not on every score call, which is what made 50,000 local-search
 * iterations unusably slow.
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
            int offSpread,
            int offConcentration) {
    }

    private final EngineInput input;
    private final DemandGrid grid;
    private final FeasibilityChecker checker;
    private final OffPolicy policy;
    private final AvailabilityIndex availability;

    public RosterScorer(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.checker = new FeasibilityChecker(input, grid);
        this.policy = new OffPolicy(input, grid);
        this.availability = new AvailabilityIndex(input, grid.days());
    }

    /**
     * Score an arbitrary set of already-built cells. Repair uses this after merging the
     * fresh plan with the manager's locks, so the persisted score describes the plan that
     * is actually written instead of a different plan that was never shown.
     */
    public Score scoreCells(List<RosterPlan.Cell> cells) {
        RosterState state = RosterState.create(input, grid);
        Map<Long, Integer> employeeIndex = new HashMap<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            employeeIndex.put(state.employeeId(e), e);
        }
        Map<java.time.LocalDate, Integer> dayIndex = new HashMap<>();
        for (int d = 0; d < state.dayCount(); d++) {
            dayIndex.put(state.day(d), d);
        }
        for (RosterPlan.Cell cell : cells) {
            Integer e = employeeIndex.get(cell.employeeId());
            Integer d = dayIndex.get(cell.day());
            if (e == null || d == null) {
                continue;
            }
            if (cell.status() == DayStatus.WORKING) {
                Long brand = grid.brandOf(cell.brandProcessId());
                if (brand != null) {
                    state.setBrand(e, d, brand);
                }
                state.setRelief(e, d, cell.relief());
            } else if (cell.status() == DayStatus.WEEKLY_OFF) {
                state.setWeeklyOff(e, d, true);
            }
        }
        return score(state);
    }

    public Score score(RosterState state) {
        List<RosterPlan.Cell> cells = state.toCells();
        Map<Long, Map<LocalDate, Integer>> covered = CoverageCounter.count(input, grid, cells);
        int[] weekend = new int[state.employeeCount()];
        int[] offs = new int[state.employeeCount()];
        int[] prefMiss = new int[state.employeeCount()];
        int[] companyOffByDay = new int[state.dayCount()];

        for (int e = 0; e < state.employeeCount(); e++) {
            EngineInput.EmployeeDef employee = state.employee(e);
            for (int d = 0; d < state.dayCount(); d++) {
                LocalDate day = state.day(d);
                if (state.brandAt(e, d) != 0) {
                    if (RosterState.isWeekend(day)) {
                        weekend[e]++;
                    }
                } else if (state.isWeeklyOff(e, d) && !state.isBlocked(e, d)) {
                    offs[e]++;
                    companyOffByDay[d]++;
                    if (policy.countsPreferenceMiss(employee, day)) {
                        prefMiss[e]++;
                    }
                }
            }
        }

        int uncovered = 0;
        int underMin = 0;
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            for (LocalDate day : grid.days()) {
                int required = grid.required(bp.id(), day);
                if (required == 0) {
                    continue;
                }
                int have = CoverageCounter.covered(covered, bp.id(), day);
                int deficit = required - have;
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
            int longest = state.longestRun(e);
            if (longest > RestRules.MAX_CONSECUTIVE_DAYS) {
                consecutive++;
            }
            restGap += Math.max(0, longest - RestRules.MAX_CONSECUTIVE_DAYS);
            preferenceMiss += prefMiss[e];
            int target = policy.requiredOffs(state.employee(e), availability);
            offSpread += Math.abs(offs[e] - target);
        }

        int maxWeekend = 0;
        int minWeekend = state.employeeCount() == 0 ? 0 : Integer.MAX_VALUE;
        for (int e = 0; e < state.employeeCount(); e++) {
            maxWeekend = Math.max(maxWeekend, weekend[e]);
            minWeekend = Math.min(minWeekend, weekend[e]);
        }
        int weekendImbalance = state.employeeCount() == 0 ? 0 : maxWeekend - minWeekend;

        int offConcentration = 0;
        for (int d = 0; d < companyOffByDay.length; d++) {
            int companyLimit = input.offCaps().companyLimit(
                    state.employeeCount(), state.day(d).getDayOfWeek());
            if (companyOffByDay[d] > companyLimit) {
                offConcentration += companyOffByDay[d] - companyLimit;
            }
        }

        EngineInput.ScoringWeights w = input.weights();
        long total = (long) w.uncovered() * uncovered
                + (long) w.underMin() * underMin
                + (long) w.consecutive() * consecutive
                + (long) w.restGap() * restGap
                + (long) w.preferenceMiss() * preferenceMiss
                + (long) w.weekendImbalance() * weekendImbalance
                + (long) w.offSpread() * offSpread
                + (long) w.offConcentration() * offConcentration;

        return new Score(total, uncovered, underMin, consecutive, restGap,
                preferenceMiss, weekendImbalance, offSpread, offConcentration);
    }
}
