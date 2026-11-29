package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Phase 3. Seeded, iteration-capped local search over three moves:
 *
 *   M1 swap    - two employees exchange brands on the same day
 *   M2 off     - an off day moves to a different day for the same employee
 *   M3 steal   - an employee moves to a brand-process that is short that day
 *
 * The seed and the iteration cap are the whole determinism story: same input and same
 * seed produce the same roster, byte for byte, because the only randomness is this
 * Random instance and no move is accepted on a tie.
 */
public final class LocalSearch {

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
            if (!changed) {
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
        long b1 = state.brandProcessAt(e1, d);
        long b2 = state.brandProcessAt(e2, d);
        if (b1 == 0 || b2 == 0 || b1 == b2) {
            return false;
        }
        LocalDate day = state.day(d);
        if (!state.canServe(e2, b1, day) || !state.canServe(e1, b2, day)) {
            return false;
        }
        state.setBrandProcess(e1, d, b2);
        state.setBrandProcess(e2, d, b1);
        return true;
    }

    /** M2: move an off day to another free day, keeping the off count constant. */
    private boolean moveOff(RosterState state) {
        int e = random.nextInt(state.employeeCount());
        int working = random.nextInt(state.dayCount());
        int free = random.nextInt(state.dayCount());
        long brand = state.brandProcessAt(e, working);
        if (brand == 0 || state.isBlocked(e, working)) {
            return false;
        }
        if (!state.isAvailable(e, free)) {
            return false;
        }
        if (!state.canServe(e, brand, state.day(free))) {
            return false;
        }
        state.setBrandProcess(e, working, 0);
        state.setWeeklyOff(e, working, true);
        state.setWeeklyOff(e, free, false);
        state.setBrandProcess(e, free, brand);
        return true;
    }

    /** M3: move an employee from a covered brand to one that is short that day. */
    private boolean stealSlot(RosterState state) {
        int d = random.nextInt(state.dayCount());
        LocalDate day = state.day(d);
        List<EngineInput.BrandProcessDef> deficits = new ArrayList<>();
        for (EngineInput.BrandProcessDef bp : grid.brandProcesses()) {
            int required = grid.required(bp.id(), day);
            if (required <= 0) {
                continue;
            }
            int have = 0;
            for (int e = 0; e < state.employeeCount(); e++) {
                if (state.brandProcessAt(e, d) == bp.id()) {
                    have++;
                }
            }
            if (have < required) {
                deficits.add(bp);
            }
        }
        if (deficits.isEmpty()) {
            return false;
        }
        EngineInput.BrandProcessDef target = deficits.get(random.nextInt(deficits.size()));
        int e = random.nextInt(state.employeeCount());
        long current = state.brandProcessAt(e, d);
        if (current == 0 || current == target.id()) {
            return false;
        }
        if (!state.canServe(e, target.id(), day)) {
            return false;
        }
        state.setBrandProcess(e, d, target.id());
        return true;
    }
}
