package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Phase 3. Seeded, iteration-capped local search over four moves:
 *
 *   M1 swap    - two employees exchange brands on the same day
 *   M2 move    - one employee swaps an off day with one of their own working days
 *   M3 off-swap- two employees exchange their off days
 *   M4 steal   - an employee moves to a brand that is short that day
 *
 * Every accepted state still obeys the rest rule, keeps the ISO-week entitlement from
 * getting worse, and never increases the number of offs over the daily cap. Coverage is
 * measured per brand-day through the shared counter, so a move that only shuffles rows
 * does not look like an improvement.
 *
 * The seed and the iteration cap are the whole determinism story: same input and same
 * seed produce the same roster, byte for byte, because the only randomness is this
 * Random instance and no move is accepted on a tie.
 */
public final class LocalSearch {

    private final EngineInput input;
    private final DemandGrid grid;
    private final RosterScorer scorer;
    private final AssignmentIndex assignments;
    private final OffPolicy policy;
    private final AvailabilityIndex availability;
    private final Random random;
    private final int iterations;

    public LocalSearch(EngineInput input, DemandGrid grid, RosterScorer scorer, long seed,
            int iterations) {
        this.input = input;
        this.grid = grid;
        this.scorer = scorer;
        this.assignments = new AssignmentIndex(input);
        this.policy = new OffPolicy(input, grid);
        this.availability = new AvailabilityIndex(input, grid.days());
        this.random = new Random(seed);
        this.iterations = iterations;
    }

    public void improve(RosterState state) {
        if (state.employeeCount() == 0 || state.dayCount() == 0 || iterations <= 0) {
            return;
        }
        RosterScorer.Score current = scorer.score(state);
        int currentIsoMiss = isoMissing(state);
        int currentCapExcess = capExcess(state);
        for (int i = 0; i < iterations; i++) {
            RosterState candidate = state.copy();
            boolean changed = switch (random.nextInt(4)) {
                case 0 -> swapBrands(candidate);
                case 1 -> moveOff(candidate);
                case 2 -> swapOffs(candidate);
                default -> stealSlot(candidate);
            };
            if (!changed || !respectsRest(candidate)) {
                continue;
            }
            int candidateIsoMiss = isoMissing(candidate);
            if (candidateIsoMiss > currentIsoMiss) {
                continue;
            }
            int candidateCapExcess = capExcess(candidate);
            if (candidateCapExcess > currentCapExcess) {
                continue;
            }
            RosterScorer.Score next = scorer.score(candidate);
            if (next.total() < current.total()) {
                state.replaceWith(candidate);
                current = next;
                currentIsoMiss = candidateIsoMiss;
                currentCapExcess = candidateCapExcess;
            }
        }
    }

    /** M1: two employees swap brands on the same day, when each can serve the other's brand. */
    private boolean swapBrands(RosterState state) {
        int e1 = random.nextInt(state.employeeCount());
        int e2 = random.nextInt(state.employeeCount());
        if (e1 == e2) {
            return false;
        }
        int d = random.nextInt(state.dayCount());
        long b1 = state.brandAt(e1, d);
        long b2 = state.brandAt(e2, d);
        if (b1 == 0 || b2 == 0 || b1 == b2) {
            return false;
        }
        LocalDate day = state.day(d);
        if (!state.canServeBrand(e2, b1, day) || !state.canServeBrand(e1, b2, day)) {
            return false;
        }
        state.setBrand(e1, d, b2);
        state.setBrand(e2, d, b1);
        return true;
    }

    /**
     * M2: move an existing off to a working day of the same employee. The brand follows
     * the person, so the off count and the number of covered days both stay constant.
     */
    private boolean moveOff(RosterState state) {
        int e = random.nextInt(state.employeeCount());
        EngineInput.EmployeeDef employee = state.employee(e);
        int off = -1;
        for (int attempt = 0; attempt < 8 && off < 0; attempt++) {
            int d = random.nextInt(state.dayCount());
            if (state.isWeeklyOff(e, d) && !state.isBlocked(e, d)
                    && !state.isHolidayDay(e, d)) {
                off = d;
            }
        }
        if (off < 0) {
            return false;
        }
        int target = random.nextInt(state.dayCount());
        long brand = state.brandAt(e, target);
        if (target == off || brand == 0 || state.isBlocked(e, target)
                || state.isHolidayDay(e, target) || !state.isSchedulable(e, target)) {
            return false;
        }
        /*
         * FIXED means the weekly off belongs on the preferred weekday. Local search used
         * to move it anywhere, silently destroying the one hard preference the placer had
         * honoured.
         */
        if (policy.isFixed(employee)
                && (!policy.isPreferred(employee, state.day(target))
                        || !policy.isPreferred(employee, state.day(off)))) {
            return false;
        }
        if (!state.canServeBrand(e, brand, state.day(off))) {
            return false;
        }
        state.setWeeklyOff(e, off, false);
        state.setWeeklyOff(e, target, true);
        state.setBrand(e, off, brand);
        state.setBrand(e, target, 0);
        return true;
    }

    /** M3: two employees exchange their off days, keeping every off count constant. */
    private boolean swapOffs(RosterState state) {
        int e1 = random.nextInt(state.employeeCount());
        int e2 = random.nextInt(state.employeeCount());
        if (e1 == e2) {
            return false;
        }
        int d1 = random.nextInt(state.dayCount());
        int d2 = random.nextInt(state.dayCount());
        if (d1 == d2 || !state.isWeeklyOff(e1, d1) || !state.isWeeklyOff(e2, d2)) {
            return false;
        }
        if (state.isBlocked(e1, d2) || state.isBlocked(e2, d1)) {
            return false;
        }
        if (state.isHolidayDay(e1, d2) || state.isHolidayDay(e2, d1)) {
            return false;
        }
        if (!state.isAvailable(e1, d2) || !state.isAvailable(e2, d1)) {
            return false;
        }
        EngineInput.EmployeeDef first = state.employee(e1);
        EngineInput.EmployeeDef second = state.employee(e2);
        if (policy.isFixed(first) && !policy.isPreferred(first, state.day(d2))) {
            return false;
        }
        if (policy.isFixed(second) && !policy.isPreferred(second, state.day(d1))) {
            return false;
        }
        state.setWeeklyOff(e1, d1, false);
        state.setWeeklyOff(e2, d2, false);
        state.setWeeklyOff(e1, d2, true);
        state.setWeeklyOff(e2, d1, true);
        return true;
    }

    /** M4: move an employee from a covered brand to one that is short that day. */
    private boolean stealSlot(RosterState state) {
        int d = random.nextInt(state.dayCount());
        LocalDate day = state.day(d);
        List<Long> deficits = new ArrayList<>();
        for (long brandId : grid.brandIdsByPriority()) {
            if (brandDeficit(state, d, day, brandId) > 0) {
                deficits.add(brandId);
            }
        }
        if (deficits.isEmpty()) {
            return false;
        }
        long target = deficits.get(random.nextInt(deficits.size()));
        int e = random.nextInt(state.employeeCount());
        long current = state.brandAt(e, d);
        if (current == 0 || current == target) {
            return false;
        }
        if (!state.canServeBrand(e, target, day)) {
            return false;
        }
        state.setBrand(e, d, target);
        return true;
    }

    private int brandDeficit(RosterState state, int d, LocalDate day, long brandId) {
        Map<Long, Integer> covered = new HashMap<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            if (state.brandAt(e, d) == brandId) {
                for (long bp : grid.openAssignedProcesses(state.employeeId(e), brandId, day)) {
                    covered.merge(bp, 1, Integer::sum);
                }
            }
        }
        int deficit = 0;
        for (EngineInput.BrandProcessDef bp : grid.brandProcesses(brandId)) {
            int required = grid.required(bp.id(), day);
            if (required > 0) {
                deficit += Math.max(0, required - covered.getOrDefault(bp.id(), 0));
            }
        }
        return deficit;
    }

    private boolean respectsRest(RosterState state) {
        for (int e = 0; e < state.employeeCount(); e++) {
            if (state.longestRun(e) > RestRules.MAX_CONSECUTIVE_DAYS) {
                return false;
            }
        }
        return true;
    }

    private int isoMissing(RosterState state) {
        int missing = 0;
        for (int e = 0; e < state.employeeCount(); e++) {
            EngineInput.EmployeeDef employee = state.employee(e);
            if (employee.rule() != EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK) {
                continue;
            }
            Map<String, Integer> byWeek = new HashMap<>();
            for (int d = 0; d < state.dayCount(); d++) {
                if (state.isWeeklyOff(e, d) && !state.isBlocked(e, d)) {
                    byWeek.merge(RestRules.isoWeekKey(state.day(d)), 1, Integer::sum);
                }
            }
            for (OffPolicy.WeekRequirement week : policy.requirements(employee, availability, byWeek)) {
                missing += week.missing();
            }
        }
        return missing;
    }

    private int capExcess(RosterState state) {
        int[] companyByDay = new int[state.dayCount()];
        Map<Long, int[]> podByDay = new HashMap<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            long podId = state.employee(e).podId();
            for (int d = 0; d < state.dayCount(); d++) {
                if (state.isWeeklyOff(e, d) && !state.isBlocked(e, d)) {
                    companyByDay[d]++;
                    podByDay.computeIfAbsent(podId, key -> new int[state.dayCount()])[d]++;
                }
            }
        }
        int excess = 0;
        for (int d = 0; d < companyByDay.length; d++) {
            int companyLimit = input.offCaps().companyLimit(
                    state.employeeCount(), state.day(d).getDayOfWeek());
            excess += Math.max(0, companyByDay[d] - companyLimit);
        }
        for (Map.Entry<Long, int[]> pod : podByDay.entrySet()) {
            long podId = pod.getKey();
            int size = (int) input.employees().stream()
                    .filter(employee -> employee.podId() == podId)
                    .count();
            for (int d = 0; d < state.dayCount(); d++) {
                int podLimit = input.offCaps().podLimit(size, state.day(d).getDayOfWeek());
                excess += Math.max(0, pod.getValue()[d] - podLimit);
            }
        }
        return excess;
    }
}
