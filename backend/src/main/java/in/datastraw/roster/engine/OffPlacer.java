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
 * Offs are placed most-constrained-first. Each candidate day is charged for the
 * coverage it would destroy per brand-PROCESS (not per brand), for how far it pushes
 * the company or pod over the daily off cap, and for how many working days it removes.
 * A sole owner of an open process is protected; when a cap still cannot be met the
 * validator reports it instead of the placer silently exceeding it.
 *
 * Rest is a hard constraint: no employee may work more than six consecutive days, and
 * the search starts from the run carried in from the previous month. An off is never
 * placed on a regular closed weekday or a public holiday, because those days do not
 * need a WEEKLY_OFF and a holiday does not credit rest at all.
 *
 * ONE_PER_ISO_WEEK employees get a post-pass that moves a surplus off into a week that
 * is short, so a month boundary cannot leave week 49 empty and week 53 doubled.
 */
public final class OffPlacer {

    private static final long COVERAGE_PENALTY = 1_000_000L;
    private static final long SOLE_OWNER_PENALTY = 5_000_000L;
    private static final long CAP_PENALTY = 2_000_000L;
    private static final long WORKING_DAY_PENALTY = 2L;
    private static final long IDLE_PENALTY = 1L;
    private static final long PREFERENCE_PENALTY = 40L;
    private static final long FIXED_MISS_PENALTY = 10_000_000L;
    private static final long PREFERENCE_BONUS = 60L;
    private static final long INF = Long.MAX_VALUE / 4;

    private final EngineInput input;
    private final DemandGrid grid;
    private final OffPolicy policy;
    private final AvailabilityIndex availability;
    private final AssignmentIndex assignments;
    private final int[] companyOffs;
    private final Map<Long, int[]> podOffs = new HashMap<>();
    private final Map<Long, int[]> processOwners = new HashMap<>();
    /** Offs already granted, per brand-process per day, so two owners cannot both rest. */
    private final Map<Long, int[]> processOffs = new HashMap<>();

    public OffPlacer(EngineInput input, DemandGrid grid, FeasibilityChecker checker) {
        this.input = input;
        this.grid = grid;
        this.policy = new OffPolicy(input, grid);
        this.availability = new AvailabilityIndex(input, grid.days());
        this.assignments = new AssignmentIndex(input);
        this.companyOffs = new int[grid.days().size()];
        indexProcessOwners();
    }

    private void indexProcessOwners() {
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            int[] owners = new int[grid.days().size()];
            for (int d = 0; d < grid.days().size(); d++) {
                LocalDate day = grid.days().get(d);
                for (EngineInput.AssignmentDef a : input.assignments()) {
                    if (a.brandProcessId() == bp.id() && a.activeOn(day)
                            && !availability.isBlocked(a.employeeId(), day, grid.days())) {
                        owners[d]++;
                    }
                }
            }
            processOwners.put(bp.id(), owners);
            processOffs.put(bp.id(), new int[grid.days().size()]);
        }
    }

    /**
     * Record or clear an off against every process the employee would otherwise have
     * covered that day. The owner count is then current after each placement, which is
     * what stops the second sole owner of a process from also being given the same day.
     */
    private void noteProcessOff(int e, int d, int delta) {
        long employeeId = input.employees().get(e).id();
        LocalDate day = grid.days().get(d);
        for (EngineInput.AssignmentDef a : assignments.assignmentsOf(employeeId)) {
            if (!a.activeOn(day)) {
                continue;
            }
            int[] offs = processOffs.get(a.brandProcessId());
            if (offs != null) {
                offs[d] += delta;
            }
        }
    }

    public void place(RosterState state) {
        List<Integer> order = new ArrayList<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            order.add(e);
        }
        order.sort(Comparator.comparingInt((Integer e) -> -soleOwnership(e))
                .thenComparingInt(e -> e));
        for (int e : order) {
            placeFor(state, e);
        }
    }

    /** How many open processes this employee alone can serve - the scarcer, the earlier. */
    private int soleOwnership(int e) {
        long employeeId = input.employees().get(e).id();
        int sole = 0;
        for (EngineInput.AssignmentDef a : assignments.assignmentsOf(employeeId)) {
            if (assignments.isSoleOwner(a.brandProcessId(), employeeId, grid)) {
                sole++;
            }
        }
        return sole;
    }

    private void placeFor(RosterState state, int e) {
        EngineInput.EmployeeDef employee = state.employee(e);
        long employeeId = employee.id();
        int n = state.dayCount();
        boolean[] schedulable = policy.schedulable(employee, availability);
        boolean[] holiday = new boolean[n];
        for (int d = 0; d < n; d++) {
            holiday[d] = holidayApplies(employeeId, state.day(d));
        }
        int target = Math.min(policy.requiredOffs(employee, availability), countTrue(schedulable));
        if (target <= 0) {
            return;
        }

        /*
         * FIXED is a mandatory weekday, not a soft preference. Restrict the placer to
         * the preferred weekdays when there are enough of them to satisfy the target;
         * only when the calendar physically cannot provide that many do we fall back to
         * any schedulable day, and the validator reports the fixed-day miss.
         */
        boolean[] offAllowed = new boolean[n];
        int preferredCandidates = 0;
        for (int d = 0; d < n; d++) {
            offAllowed[d] = schedulable[d] && !state.isBlocked(e, d) && !holiday[d];
            if (offAllowed[d] && policy.isPreferred(employee, state.day(d))) {
                preferredCandidates++;
            }
        }
        /*
         * A FIXED weekday is not just a preference: every occurrence of that weekday is
         * the person's off. That can be one more off than the plain rest minimum (a month
         * with five Sundays needs five offs, not four), so the target has to grow to the
         * number of fixed days the calendar actually offers. Otherwise the strict filter
         * below would leave no feasible path and the placer would place no off at all.
         */
        if (policy.isFixed(employee)) {
            target = Math.max(target, preferredCandidates);
        }
        boolean strictFixed = policy.isFixed(employee) && preferredCandidates >= target;
        if (strictFixed) {
            for (int d = 0; d < n; d++) {
                offAllowed[d] = offAllowed[d] && policy.isPreferred(employee, state.day(d));
            }
        }

        /*
         * The dynamic program is allowed up to one off per schedulable day, then we take
         * the smallest feasible count at or above the entitlement. Requiring exactly the
         * entitlement can dead-end: a run carried in from the previous month plus a
         * closed/holiday day can leave no valid break point at that exact count. The old
         * code then returned without placing any off, which produced a seven-day run.
         * An extra rest day is safe; no rest day is not.
         */
        int maxTarget = countTrue(schedulable);
        long[][][] dp = new long[n + 1][maxTarget + 1][RestRules.MAX_CONSECUTIVE_DAYS + 1];
        boolean[][][] seen = new boolean[n + 1][maxTarget + 1][RestRules.MAX_CONSECUTIVE_DAYS + 1];
        int[][][] prevK = new int[n + 1][maxTarget + 1][RestRules.MAX_CONSECUTIVE_DAYS + 1];
        int[][][] prevR = new int[n + 1][maxTarget + 1][RestRules.MAX_CONSECUTIVE_DAYS + 1];
        boolean[][][] tookOff = new boolean[n + 1][maxTarget + 1][RestRules.MAX_CONSECUTIVE_DAYS + 1];
        for (long[][] a : dp) {
            for (long[] b : a) {
                Arrays.fill(b, INF);
            }
        }
        int carried = input.carryFor(employeeId);
        dp[0][0][carried] = 0;
        seen[0][0][carried] = true;

        for (int d = 0; d < n; d++) {
            long cost = offCost(state, e, d, schedulable[d], holiday[d]);
            for (int k = 0; k <= maxTarget; k++) {
                for (int r = 0; r <= RestRules.MAX_CONSECUTIVE_DAYS; r++) {
                    if (!seen[d][k][r]) {
                        continue;
                    }
                    long base = dp[d][k][r];
                    if (schedulable[d]) {
                        if (r < RestRules.MAX_CONSECUTIVE_DAYS) {
                            relax(dp, seen, prevK, prevR, tookOff,
                                    d + 1, k, r + 1, base, k, r, false);
                        }
                        /*
                         * The day may also end up unassigned: DayAssigner is not forced to
                         * work every schedulable day, and resting on a public holiday the
                         * employee cannot take as a WEEKLY_OFF is a real break. This is only
                         * needed once the carried run has already reached the limit - allowing
                         * it earlier would let the planner idle people instead of assigning
                         * them. Without it a carried run of six plus a worked holiday on the
                         * first day of the month left the dynamic program with no legal move.
                         */
                        if (r >= RestRules.MAX_CONSECUTIVE_DAYS && !offAllowed[d]) {
                            relax(dp, seen, prevK, prevR, tookOff,
                                    d + 1, k, 0, base + IDLE_PENALTY, k, r, false);
                        }
                    } else {
                        relax(dp, seen, prevK, prevR, tookOff, d + 1, k, 0, base, k, r, false);
                    }
                    if (offAllowed[d] && k < maxTarget) {
                        relax(dp, seen, prevK, prevR, tookOff,
                                d + 1, k + 1, 0, base + cost, k, r, true);
                    }
                }
            }
        }

        int chosenK = -1;
        int bestR = -1;
        long bestCost = INF;
        for (int candidate = target; candidate <= maxTarget && chosenK < 0; candidate++) {
            for (int r = 0; r <= RestRules.MAX_CONSECUTIVE_DAYS; r++) {
                if (seen[n][candidate][r] && dp[n][candidate][r] < bestCost) {
                    bestCost = dp[n][candidate][r];
                    bestR = r;
                    chosenK = candidate;
                }
            }
        }
        if (chosenK < 0) {
            return;
        }

        boolean[] chosen = new boolean[n];
        int k = chosenK;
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
            if (chosen[d]) {
                state.setWeeklyOff(e, d, true);
                companyOffs[d]++;
                podOffs.computeIfAbsent(employee.podId(), key -> new int[n])[d]++;
                noteProcessOff(e, d, +1);
            }
        }
        if (employee.rule() == EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK) {
            enforceIsoWeeks(state, e, schedulable, holiday);
        }
    }

    /**
     * Guarantee at least the required number of rest credits in every ISO week the month
     * touches. The dynamic program places the right number of offs but does not know
     * week boundaries, so a month that starts or ends mid-week can leave the boundary
     * week empty. First try to move an off from a week with spare credit; if the rest
     * rule blocks every move, add one in the short week - an extra rest day is safe,
     * an unmet mandatory week is not.
     */
    private void enforceIsoWeeks(RosterState state, int e, boolean[] schedulable, boolean[] holiday) {
        EngineInput.EmployeeDef employee = state.employee(e);
        int n = state.dayCount();
        for (int guard = 0; guard < n; guard++) {
            List<OffPolicy.WeekRequirement> requirements = policy.requirements(employee,
                    availability, offsByWeek(state, e));
            OffPolicy.WeekRequirement missing = requirements.stream()
                    .filter(w -> w.missing() > 0)
                    .findFirst().orElse(null);
            if (missing == null) {
                return;
            }
            Set<String> spareWeeks = new java.util.HashSet<>();
            for (OffPolicy.WeekRequirement week : requirements) {
                if (week.credited() > week.required()) {
                    spareWeeks.add(week.isoWeek());
                }
            }
            if (!fillWeek(state, e, missing.isoWeek(), spareWeeks, schedulable, holiday)) {
                return;
            }
        }
    }

    private boolean fillWeek(RosterState state, int e, String targetWeek, Set<String> spareWeeks,
            boolean[] schedulable, boolean[] holiday) {
        for (int add = 0; add < state.dayCount(); add++) {
            if (!schedulable[add] || holiday[add] || state.isWeeklyOff(e, add)
                    || !targetWeek.equals(RestRules.isoWeekKey(state.day(add)))) {
                continue;
            }
            for (int remove = 0; remove < state.dayCount(); remove++) {
                if (!state.isWeeklyOff(e, remove)
                        || !spareWeeks.contains(RestRules.isoWeekKey(state.day(remove)))) {
                    continue;
                }
                if (restHoldsWith(state, e, remove, add, schedulable)) {
                    moveOff(state, e, remove, add);
                    return true;
                }
            }
            // No rest-safe move exists; an extra rest day is the safe fallback.
            state.setWeeklyOff(e, add, true);
            companyOffs[add]++;
            podOffs.computeIfAbsent(state.employee(e).podId(), key -> new int[state.dayCount()])[add]++;
            noteProcessOff(e, add, +1);
            return true;
        }
        return false;
    }

    private void moveOff(RosterState state, int e, int remove, int add) {
        state.setWeeklyOff(e, remove, false);
        companyOffs[remove]--;
        podOffs.computeIfAbsent(state.employee(e).podId(), key -> new int[state.dayCount()])[remove]--;
        noteProcessOff(e, remove, -1);
        state.setWeeklyOff(e, add, true);
        companyOffs[add]++;
        podOffs.computeIfAbsent(state.employee(e).podId(), key -> new int[state.dayCount()])[add]++;
        noteProcessOff(e, add, +1);
    }

    private boolean restHoldsWith(RosterState state, int e, int removedOff, int addedOff,
            boolean[] schedulable) {
        boolean[] working = new boolean[state.dayCount()];
        for (int d = 0; d < state.dayCount(); d++) {
            boolean off = state.isWeeklyOff(e, d);
            if (d == removedOff) {
                off = false;
            }
            if (d == addedOff) {
                off = true;
            }
            working[d] = schedulable[d] && !off;
        }
        return RestRules.longestRun(input.carryFor(state.employeeId(e)), working)
                <= RestRules.MAX_CONSECUTIVE_DAYS;
    }

    private static Map<String, Integer> offsByWeek(RosterState state, int e) {
        Map<String, Integer> out = new HashMap<>();
        for (int d = 0; d < state.dayCount(); d++) {
            if (state.isWeeklyOff(e, d)) {
                out.merge(RestRules.isoWeekKey(state.day(d)), 1, Integer::sum);
            }
        }
        return out;
    }

    /**
     * True only when every open process this employee is assigned to is closed by a
     * holiday that day. A holiday on one brand must not stop an employee who still has
     * another brand open that day from taking a weekly off elsewhere.
     */
    private boolean holidayApplies(long employeeId, LocalDate day) {
        boolean anyOpen = false;
        for (EngineInput.AssignmentDef a : assignments.assignmentsOf(employeeId)) {
            if (!a.activeOn(day)) {
                continue;
            }
            EngineInput.BrandProcessDef bp = grid.brandProcess(a.brandProcessId());
            if (bp == null || !bp.openOn(day.getDayOfWeek())) {
                continue;
            }
            anyOpen = true;
            if (!grid.isHoliday(bp.brandId(), day)) {
                return false;
            }
        }
        return anyOpen;
    }

    private long offCost(RosterState state, int e, int d, boolean schedulable, boolean holiday) {
        long cost = 0;
        if (schedulable && !holiday) {
            long employeeId = state.employeeId(e);
            int openProcesses = 0;
            for (EngineInput.BrandProcessDef bp : grid.brandProcesses()) {
                int required = grid.required(bp.id(), state.day(d));
                if (required <= 0 || !assignments.assignedTo(employeeId, bp.id(), state.day(d))) {
                    continue;
                }
                openProcesses++;
                int[] owners = processOwners.get(bp.id());
                int[] granted = processOffs.get(bp.id());
                int alreadyOff = granted == null ? 0 : granted[d];
                int remaining = (owners == null ? 0 : owners[d]) - 1 - alreadyOff;
                if (remaining < required) {
                    cost += COVERAGE_PENALTY * (required - remaining);
                }
                if (remaining <= 0) {
                    cost += SOLE_OWNER_PENALTY;
                }
            }
            cost += WORKING_DAY_PENALTY * Math.max(1, openProcesses);

            int companyLimit = input.offCaps().companyLimit(
                    state.employeeCount(), state.day(d).getDayOfWeek());
            if (companyOffs[d] + 1 > companyLimit) {
                cost += CAP_PENALTY * (companyOffs[d] + 1 - companyLimit);
            }
            int[] pod = podOffs.get(state.employee(e).podId());
            int podEmployees = (int) input.employees().stream()
                    .filter(emp -> emp.podId() == state.employee(e).podId()).count();
            int podLimit = input.offCaps().podLimit(podEmployees, state.day(d).getDayOfWeek());
            if (pod != null && pod[d] + 1 > podLimit) {
                cost += CAP_PENALTY * (pod[d] + 1 - podLimit);
            }

            /*
             * Only FIXED and PREFERRED employees have an opinion about the weekday.
             * FLEXIBLE gets no bonus at all, otherwise it would be pulled toward whatever
             * day happens to carry a preferredOffDays entry and the stagger would vanish.
             */
            EngineInput.OffPreference preference = state.employee(e).preference();
            if (preference != EngineInput.OffPreference.FLEXIBLE
                    && policy.isPreferred(state.employee(e), state.day(d))) {
                cost -= PREFERENCE_BONUS;
            } else if (preference == EngineInput.OffPreference.FIXED) {
                cost += FIXED_MISS_PENALTY;
            } else if (preference == EngineInput.OffPreference.PREFERRED) {
                cost += PREFERENCE_PENALTY;
            }
            // Deterministic stagger: two employees with otherwise equal options pick
            // different days instead of all clustering on the same weekday.
            cost += Math.floorMod(state.employeeId(e) * 31 + d * 17L, 5L);
        }
        return cost;
    }

    private static int countTrue(boolean[] values) {
        int count = 0;
        for (boolean value : values) {
            if (value) {
                count++;
            }
        }
        return count;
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
