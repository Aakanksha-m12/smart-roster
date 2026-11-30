package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Phase 3. Seeded, iteration-capped local search over three moves:
 *
 *   M1 swap    - two employees exchange brands on the same day
 *   M2 off     - an off day moves to a different day for the same employee
 *   M3 steal   - an employee moves to a brand that is short that day
 *
 * Every accepted state must still obey the rest rule: a move that would create a run of
 * seven working days is discarded before scoring. Coverage is measured per brand-day, so
 * M3 targets brands with an actual deficit rather than a process that happens to be low.
 *
 * The seed and the iteration cap are the whole determinism story: same input and same
 * seed produce the same roster, byte for byte, because the only randomness is this
 * Random instance and no move is accepted on a tie.
 */
public final class LocalSearch {

    private static final int MAX_CONSECUTIVE = 6;

    private final EngineInput input;
    private final DemandGrid grid;
    private final RosterScorer scorer;
    private final Random random;
    private final int iterations;

    public LocalSearch(EngineInput input, DemandGrid grid, RosterScorer scorer, long seed, int iterations) {
        this.input = input;
        this.grid = grid;
        this.scorer = scorer;
        this.random = new Random(seed);
        this.iterations = iterations;
    }

    public void improve(RosterState state) {
        if (state.employeeCount() == 0 || state.dayCount() == 0) {
            return;
        }
        RosterScorer.Score current = scorer.score(state);
        for (int i = 0; i < iterations; i++) {
            RosterState candidate = state.copy();
            boolean changed = switch (random.nextInt(3)) {
                case 0 -> swapBrands(candidate);
                case 1 -> moveOff(candidate);
                default -> stealSlot(candidate);
            };
            if (!changed || !respectsRest(candidate)) {
                continue;
            }
            RosterScorer.Score next = scorer.score(candidate);
            if (next.total() < current.total()) {
                state.replaceWith(candidate);
                current = next;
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

    /** M2: move an off day to another free day, keeping the off count constant. */
    private boolean moveOff(RosterState state) {
        int e = random.nextInt(state.employeeCount());
        int working = random.nextInt(state.dayCount());
        int free = random.nextInt(state.dayCount());
        if (working == free) {
            return false;
        }
        long brand = state.brandAt(e, working);
        if (brand == 0 || state.isBlocked(e, working)) {
            return false;
        }
        if (!state.isAvailable(e, free)) {
            return false;
        }
        LocalDate freeDay = state.day(free);
        if (!state.canServeBrand(e, brand, freeDay)) {
            return false;
        }
        state.setBrand(e, working, 0);
        state.setWeeklyOff(e, working, true);
        state.setWeeklyOff(e, free, false);
        state.setBrand(e, free, brand);
        return true;
    }

    /** M3: move an employee from a covered brand to one that is short that day. */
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
            if (state.longestRun(e) > MAX_CONSECUTIVE) {
                return false;
            }
        }
        return true;
    }
}
