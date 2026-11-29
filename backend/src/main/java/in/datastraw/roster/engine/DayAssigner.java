package in.datastraw.roster.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Phase 2. Fills each day's open brand-processes with available employees.
 *
 * The daily decision is which brand an employee serves, not which brand-process, so a
 * person can never be double-booked. Slots are filled greedily by marginal score gain
 * (covering a required slot dominates every other term) and then improved by the
 * 2-opt and reassignment moves in LocalSearch.
 */
public final class DayAssigner {

    private final EngineInput input;
    private final DemandGrid grid;

    public DayAssigner(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
    }

    public void assign(RosterState state) {
        List<EngineInput.BrandProcessDef> ordered = new ArrayList<>(grid.brandProcesses());
        ordered.sort(Comparator.comparingInt(EngineInput.BrandProcessDef::priority)
                .thenComparingLong(EngineInput.BrandProcessDef::id));

        for (int d = 0; d < state.dayCount(); d++) {
            LocalDate day = state.day(d);
            for (EngineInput.BrandProcessDef bp : ordered) {
                int required = grid.required(bp.id(), day);
                if (required <= 0) {
                    continue;
                }
                int have = countServing(state, d, bp.id());
                for (int slot = have; slot < required; slot++) {
                    int best = pick(state, d, day, bp);
                    if (best < 0) {
                        break;
                    }
                    state.setBrandProcess(best, d, bp.id());
                }
            }
        }
    }

    private int countServing(RosterState state, int d, long brandProcessId) {
        int count = 0;
        for (int e = 0; e < state.employeeCount(); e++) {
            if (state.brandProcessAt(e, d) == brandProcessId) {
                count++;
            }
        }
        return count;
    }

    private int pick(RosterState state, int d, LocalDate day, EngineInput.BrandProcessDef bp) {
        int best = -1;
        long bestGain = Long.MIN_VALUE;
        for (int e = 0; e < state.employeeCount(); e++) {
            if (!state.isAvailable(e, d)) {
                continue;
            }
            if (!state.canServe(e, bp.id(), day)) {
                continue;
            }
            long gain = marginalGain(state, e, d, day);
            if (gain > bestGain) {
                bestGain = gain;
                best = e;
            }
        }
        return best;
    }

    private long marginalGain(RosterState state, int e, int d, LocalDate day) {
        EngineInput.ScoringWeights w = input.weights();
        long gain = w.uncovered();

        if (state.streakBefore(e, d) >= 6) {
            gain -= w.consecutive();
        }
        Set<DayOfWeek> preferred = state.employee(e).preferredOffDays();
        if (!preferred.isEmpty() && preferred.contains(day.getDayOfWeek())) {
            gain -= w.preferenceMiss();
        }
        if (RosterState.isWeekend(day)) {
            gain -= (long) w.weekendImbalance() * state.weekendShifts(e);
        }
        return gain;
    }
}
