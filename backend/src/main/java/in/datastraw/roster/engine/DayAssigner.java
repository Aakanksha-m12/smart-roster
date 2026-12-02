package in.datastraw.roster.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Phase 2. Fills each day's open brand-processes with available employees.
 *
 * The daily decision is which BRAND an employee serves, not which brand-process. A
 * single brand-day credits every open process of that brand the employee is assigned
 * to, so one person can cover CS, ACC and NDR at once. The loop keeps adding people to
 * a brand until every open process has its headcount, which also handles the rarer case
 * where different people own different processes of the same brand.
 *
 * Rest is a hard constraint here: an employee who has already worked six consecutive
 * days is never given a seventh. Coverage yields to rest, not the other way round.
 */
public final class DayAssigner {

    private static final int MAX_CONSECUTIVE = RestRules.MAX_CONSECUTIVE_DAYS;

    private final EngineInput input;
    private final DemandGrid grid;

    public DayAssigner(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
    }

    public void assign(RosterState state) {
        List<Long> brands = grid.brandIdsByPriority();
        for (int d = 0; d < state.dayCount(); d++) {
            LocalDate day = state.day(d);
            for (long brandId : brands) {
                assignBrand(state, d, day, brandId);
            }
        }
    }

    private void assignBrand(RosterState state, int d, LocalDate day, long brandId) {
        while (true) {
            Map<Long, Integer> covered = coveredByProcess(state, d, brandId);
            if (!hasDeficit(brandId, day, covered)) {
                return;
            }
            int best = pick(state, d, day, brandId, covered);
            if (best < 0) {
                return;
            }
            state.setBrand(best, d, brandId);
        }
    }

    /** How many people currently work this brand on this day, per process they cover. */
    private Map<Long, Integer> coveredByProcess(RosterState state, int d, long brandId) {
        Map<Long, Integer> covered = new HashMap<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            if (state.brandAt(e, d) == brandId) {
                for (long bp : grid.openAssignedProcesses(state.employeeId(e), brandId, state.day(d))) {
                    covered.merge(bp, 1, Integer::sum);
                }
            }
        }
        return covered;
    }

    private boolean hasDeficit(long brandId, LocalDate day, Map<Long, Integer> covered) {
        for (EngineInput.BrandProcessDef bp : grid.brandProcesses(brandId)) {
            int required = grid.required(bp.id(), day);
            if (required > 0 && covered.getOrDefault(bp.id(), 0) < required) {
                return true;
            }
        }
        return false;
    }

    private int pick(RosterState state, int d, LocalDate day, long brandId,
            Map<Long, Integer> covered) {
        int best = -1;
        long bestGain = Long.MIN_VALUE;
        int bestCredit = -1;
        int bestWeekend = Integer.MAX_VALUE;
        int bestHoliday = Integer.MAX_VALUE;

        for (int e = 0; e < state.employeeCount(); e++) {
            if (!state.isAvailable(e, d) || !state.canServeBrand(e, brandId, day)) {
                continue;
            }
            if (state.streakBefore(e, d) >= MAX_CONSECUTIVE) {
                continue;
            }
            int credit = marginalCredit(state, e, day, brandId, covered);
            if (credit <= 0) {
                continue;
            }
            long gain = marginalGain(state, e, d, day, credit);
            int weekend = state.weekendShifts(e);
            int holiday = state.holidayShifts(e);
            if (gain > bestGain
                    || (gain == bestGain && credit > bestCredit)
                    || (gain == bestGain && credit == bestCredit && weekend < bestWeekend)
                    || (gain == bestGain && credit == bestCredit && weekend == bestWeekend
                            && holiday < bestHoliday)) {
                bestGain = gain;
                bestCredit = credit;
                bestWeekend = weekend;
                bestHoliday = holiday;
                best = e;
            }
        }
        return best;
    }

    /** How many currently-short processes of the brand this employee would cover. */
    private int marginalCredit(RosterState state, int e, LocalDate day, long brandId,
            Map<Long, Integer> covered) {
        int credit = 0;
        for (long bp : grid.openAssignedProcesses(state.employeeId(e), brandId, day)) {
            if (covered.getOrDefault(bp, 0) < grid.required(bp, day)) {
                credit++;
            }
        }
        return credit;
    }

    private long marginalGain(RosterState state, int e, int d, LocalDate day, int credit) {
        EngineInput.ScoringWeights w = input.weights();
        long gain = (long) w.uncovered() * credit;

        Set<DayOfWeek> preferred = state.employee(e).preferredOffDays();
        if (!preferred.isEmpty() && preferred.contains(day.getDayOfWeek())) {
            gain -= w.preferenceMiss();
        }
        if (RosterState.isWeekend(day)) {
            gain -= (long) w.weekendImbalance() * state.weekendShifts(e);
        }
        if (grid.isHolidayForEmployee(state.employeeId(e), day)) {
            gain -= (long) w.weekendImbalance() * state.holidayShifts(e);
        }
        return gain;
    }
}
