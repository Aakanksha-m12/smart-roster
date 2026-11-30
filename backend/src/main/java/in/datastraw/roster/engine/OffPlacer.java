package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Phase 1. Decides each employee's weekly offs before any brand is assigned.
 *
 * Offs are placed most-constrained-first with a running availability count: the people
 * who are the only assignee of a brand pick first, and each off is charged for the
 * coverage it would destroy. A sole owner of a brand therefore takes their off on a day
 * the client calendar is already closed whenever one exists, and a multi-person brand
 * staggers its offs instead of emptying the desk on the same day.
 *
 * Within those coverage constraints a small dynamic program chooses the off days. Its
 * hard constraint is the rest rule: no employee may work more than six consecutive
 * days. Its preference is the employee's preferred weekday, then a free (already
 * closed) day, then any other working day. Rest always beats preference - when the
 * month leaves no room for four Sunday offs without a seven-day run, the off moves.
 */
public final class OffPlacer {

    private static final int MAX_CONSECUTIVE = 6;
    private static final long COVERAGE_PENALTY = 1_000_000L;
    private static final long WORKING_DAY_PENALTY = 2L;
    private static final long PREFERENCE_PENALTY = 1L;
    private static final long INF = Long.MAX_VALUE / 4;

    private final EngineInput input;
    private final DemandGrid grid;
    private final FeasibilityChecker checker;

    public OffPlacer(EngineInput input, DemandGrid grid, FeasibilityChecker checker) {
        this.input = input;
        this.grid = grid;
        this.checker = checker;
    }

    public void place(RosterState state) {
        Map<Long, int[]> available = runningAvailability(state);
        List<Integer> order = new ArrayList<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            order.add(e);
        }
        order.sort(Comparator.comparingInt((Integer e) -> -soleOwnership(e)).thenComparingInt(e -> e));
        for (int e : order) {
            placeFor(state, e, available);
        }
    }

    /** For every brand and day, how many employees could still serve it. */
    private Map<Long, int[]> runningAvailability(RosterState state) {
        Map<Long, int[]> out = new HashMap<>();
        int n = state.dayCount();
        for (long brandId : grid.brandIdsByPriority()) {
            int[] counts = new int[n];
            for (int e = 0; e < state.employeeCount(); e++) {
                long employeeId = state.employeeId(e);
                for (int d = 0; d < n; d++) {
                    if (!state.isBlocked(e, d)
                            && grid.canServeBrand(employeeId, brandId, state.day(d))) {
                        counts[d]++;
                    }
                }
            }
            out.put(brandId, counts);
        }
        return out;
    }

    /** How many brands this employee alone can serve - the scarcer, the earlier. */
    private int soleOwnership(int e) {
        long employeeId = input.employees().get(e).id();
        Set<Long> sole = new HashSet<>();
        for (EngineInput.AssignmentDef a : grid.assignmentsOf(employeeId)) {
            Long brand = grid.brandOf(a.brandProcessId());
            if (brand == null) {
                continue;
            }
            Set<Long> owners = new HashSet<>();
            for (EngineInput.AssignmentDef other : input.assignments()) {
                Long otherBrand = grid.brandOf(other.brandProcessId());
                if (otherBrand != null && otherBrand.equals(brand)) {
                    owners.add(other.employeeId());
                }
            }
            if (owners.size() == 1) {
                sole.add(brand);
            }
        }
        return sole.size();
    }

    private void placeFor(RosterState state, int e, Map<Long, int[]> available) {
        EngineInput.EmployeeDef employee = state.employee(e);
        long employeeId = employee.id();
        int n = state.dayCount();

        int placeable = 0;
        for (int d = 0; d < n; d++) {
            if (!state.isBlocked(e, d)) {
                placeable++;
            }
        }
        int target = Math.min(checker.forcedOffs(employee, state.days()), placeable);
        if (target <= 0) {
            return;
        }

        boolean[] schedulable = new boolean[n];
        for (int d = 0; d < n; d++) {
            schedulable[d] = !state.isBlocked(e, d)
                    && grid.hasOpenAssignedProcess(employeeId, state.day(d));
        }

        long[][][] dp = new long[n + 1][target + 1][MAX_CONSECUTIVE + 1];
        boolean[][][] seen = new boolean[n + 1][target + 1][MAX_CONSECUTIVE + 1];
        int[][][] prevK = new int[n + 1][target + 1][MAX_CONSECUTIVE + 1];
        int[][][] prevR = new int[n + 1][target + 1][MAX_CONSECUTIVE + 1];
        boolean[][][] tookOff = new boolean[n + 1][target + 1][MAX_CONSECUTIVE + 1];
        for (long[][] a : dp) {
            for (long[] b : a) {
                Arrays.fill(b, INF);
            }
        }
        dp[0][0][0] = 0;
        seen[0][0][0] = true;

        for (int d = 0; d < n; d++) {
            LocalDate day = state.day(d);
            long cost = offCost(state, e, d, day, schedulable[d], available);
            for (int k = 0; k <= target; k++) {
                for (int r = 0; r <= MAX_CONSECUTIVE; r++) {
                    if (!seen[d][k][r]) {
                        continue;
                    }
                    long base = dp[d][k][r];
                    if (schedulable[d]) {
                        if (r < MAX_CONSECUTIVE) {
                            relax(dp, seen, prevK, prevR, tookOff,
                                    d + 1, k, r + 1, base, k, r, false);
                        }
                    } else {
                        relax(dp, seen, prevK, prevR, tookOff,
                                d + 1, k, 0, base, k, r, false);
                    }
                    if (!state.isBlocked(e, d) && k < target) {
                        relax(dp, seen, prevK, prevR, tookOff,
                                d + 1, k + 1, 0, base + cost, k, r, true);
                    }
                }
            }
        }

        int bestR = -1;
        long bestCost = INF;
        for (int r = 0; r <= MAX_CONSECUTIVE; r++) {
            if (seen[n][target][r] && dp[n][target][r] < bestCost) {
                bestCost = dp[n][target][r];
                bestR = r;
            }
        }
        if (bestR < 0) {
            return;
        }

        boolean[] chosen = new boolean[n];
        int k = target;
        int r = bestR;
        for (int d = n - 1; d >= 0; d--) {
            if (tookOff[d + 1][k][r]) {
                chosen[d] = true;
            }
            int pk = prevK[d + 1][k][r];
            int pr = prevR[d + 1][k][r];
            k = pk;
            r = pr;
        }

        for (int d = 0; d < n; d++) {
            if (!chosen[d]) {
                continue;
            }
            state.setWeeklyOff(e, d, true);
            for (long brandId : grid.openBrands(employeeId, state.day(d))) {
                int[] counts = available.get(brandId);
                if (counts != null && counts[d] > 0) {
                    counts[d]--;
                }
            }
        }
    }

    private long offCost(RosterState state, int e, int d, LocalDate day, boolean schedulable,
            Map<Long, int[]> available) {
        long cost = 0;
        if (schedulable) {
            long employeeId = state.employeeId(e);
            int openProcesses = 0;
            for (long brandId : grid.openBrands(employeeId, day)) {
                openProcesses += grid.openAssignedProcessCount(employeeId, brandId, day);
                int required = grid.requiredBrand(brandId, day);
                if (required <= 0) {
                    continue;
                }
                int[] counts = available.get(brandId);
                if (counts != null) {
                    int remaining = counts[d] - 1;
                    if (remaining < required) {
                        cost += COVERAGE_PENALTY * (required - remaining);
                    }
                }
            }
            // A day that closes three processes is a worse day to rest than a holiday
            // that closes two, even when the employee is the only owner of the brand.
            cost += WORKING_DAY_PENALTY * Math.max(1, openProcesses);
        }
        EngineInput.EmployeeDef employee = state.employee(e);
        if (!employee.flexible() && !employee.preferredOffDays().contains(day.getDayOfWeek())) {
            cost += PREFERENCE_PENALTY;
        }
        return cost;
    }

    private static void relax(long[][][] dp, boolean[][][] seen, int[][][] prevK, int[][][] prevR,
            boolean[][][] tookOff, int nd, int nk, int nr, long cost,
            int fromK, int fromR, boolean off) {
        if (!seen[nd][nk][nr] || cost < dp[nd][nk][nr]) {
            seen[nd][nk][nr] = true;
            dp[nd][nk][nr] = cost;
            prevK[nd][nk][nr] = fromK;
            prevR[nd][nk][nr] = fromR;
            tookOff[nd][nk][nr] = off;
        }
    }
}
