package in.datastraw.roster.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Phase 1. Decides each employee's weekly offs before any brand is assigned.
 *
 * Offs are placed most-constrained-first: the people who are the only assignee of a
 * brand-process pick first, so scarce capacity is not spent on the wrong person.
 *
 * Within an employee the preferred weekday wins whenever the month offers enough of
 * them (March 2026 has exactly five Sundays, which is exactly five offs), and only
 * the leftover offs are spaced evenly across the remaining days. That is what makes
 * "Sunday off" a rule rather than a hint.
 */
public final class OffPlacer {

    private final EngineInput input;
    private final DemandGrid grid;
    private final FeasibilityChecker checker;

    public OffPlacer(EngineInput input, DemandGrid grid, FeasibilityChecker checker) {
        this.input = input;
        this.grid = grid;
        this.checker = checker;
    }

    public void place(RosterState state) {
        List<Integer> order = new ArrayList<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            order.add(e);
        }
        order.sort(Comparator.comparingInt((Integer e) -> -soleOwnership(state, e))
                .thenComparingInt(e -> e));

        for (int e : order) {
            placeFor(state, e);
        }
    }

    /** How many brand-processes this employee alone can serve - the scarcer, the earlier. */
    private int soleOwnership(RosterState state, int e) {
        long employeeId = state.employeeId(e);
        int sole = 0;
        for (EngineInput.BrandProcessDef bp : grid.brandProcesses()) {
            boolean self = false;
            int owners = 0;
            for (EngineInput.AssignmentDef a : input.assignments()) {
                if (a.brandProcessId() != bp.id()) {
                    continue;
                }
                if (a.employeeId() == employeeId) {
                    self = true;
                }
                owners++;
            }
            if (self && owners == 1) {
                sole++;
            }
        }
        return sole;
    }

    private void placeFor(RosterState state, int e) {
        EngineInput.EmployeeDef employee = state.employee(e);
        int target = checker.forcedOffs(employee, state.days());

        List<Integer> eligible = new ArrayList<>();
        for (int d = 0; d < state.dayCount(); d++) {
            if (!state.isBlocked(e, d)) {
                eligible.add(d);
            }
        }
        if (target <= 0 || eligible.isEmpty()) {
            return;
        }
        if (target >= eligible.size()) {
            for (int d : eligible) {
                state.setWeeklyOff(e, d, true);
            }
            return;
        }

        List<Integer> preferred = new ArrayList<>();
        for (int d : eligible) {
            if (employee.preferredOffDays().contains(state.day(d).getDayOfWeek())) {
                preferred.add(d);
            }
        }

        Set<Integer> chosen = new LinkedHashSet<>();
        if (preferred.size() >= target) {
            for (int k = 0; k < target; k++) {
                int idx = target == 1
                        ? 0
                        : (int) Math.round(k * (preferred.size() - 1) / (double) (target - 1));
                chosen.add(preferred.get(idx));
            }
        } else {
            chosen.addAll(preferred);
        }

        int remaining = target - chosen.size();
        for (int k = 0; k < remaining; k++) {
            int ideal = remaining == 1
                    ? eligible.size() / 2
                    : (int) Math.round(k * (eligible.size() - 1) / (double) (remaining - 1));
            chosen.add(nearestUnused(eligible, ideal, chosen));
        }

        for (int d : chosen) {
            state.setWeeklyOff(e, d, true);
        }
    }

    private int nearestUnused(List<Integer> eligible, int ideal, Set<Integer> taken) {
        int best = -1;
        int bestDistance = Integer.MAX_VALUE;
        for (int pos = 0; pos < eligible.size(); pos++) {
            int dayIndex = eligible.get(pos);
            if (taken.contains(dayIndex)) {
                continue;
            }
            int distance = Math.abs(pos - ideal);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = dayIndex;
            }
        }
        return best;
    }
}
