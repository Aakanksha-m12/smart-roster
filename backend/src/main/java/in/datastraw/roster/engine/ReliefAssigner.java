package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Phase 2b. Uses qualified, idle people as relief after minimum coverage is filled.
 *
 * Relief is deliberately separate from assignment: the person helps a brand today
 * without changing their master-data assignment. Candidates come from three pools -
 * the brand's assigned owners who are idle, trained staff in employee_eligibility, and
 * unallocated bench/Flex people who hold the skill. A candidate still has to pass the
 * rest rule and availability check, so relief never creates a seventh working day.
 */
public final class ReliefAssigner {

    private final EngineInput input;
    private final DemandGrid grid;
    private final AssignmentIndex assignments;

    public ReliefAssigner(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.assignments = new AssignmentIndex(input);
    }

    public void assign(RosterState state) {
        for (int d = 0; d < state.dayCount(); d++) {
            LocalDate day = state.day(d);
            for (long brandId : grid.brandIdsByPriority()) {
                fillBrand(state, d, day, brandId);
            }
        }
    }

    private void fillBrand(RosterState state, int d, LocalDate day, long brandId) {
        while (true) {
            Map<Long, Integer> covered = covered(state, d, day, brandId);
            long targetProcess = -1;
            for (EngineInput.BrandProcessDef bp : assignments.processesOfBrand(brandId)) {
                int required = grid.required(bp.id(), day);
                if (required > covered.getOrDefault(bp.id(), 0)) {
                    targetProcess = bp.id();
                    break;
                }
            }
            if (targetProcess < 0) {
                return;
            }
            int best = pick(state, d, day, brandId, covered);
            if (best < 0) {
                return;
            }
            /*
             * Relief means "covering a process I do not own", not merely "a brand I am not
             * assigned to". An owner of the brand's CS queue who plugs an ACC gap is relief
             * too, and used to be recorded as ordinary working, so the gap stayed in the
             * coverage table even though they were standing in it.
             */
            boolean relief = targetProcess < 0
                    || !assignments.assignedTo(state.employeeId(best), targetProcess, day);
            state.setBrand(best, d, brandId);
            state.setRelief(best, d, relief);
        }
    }

    private Map<Long, Integer> covered(RosterState state, int d, LocalDate day, long brandId) {
        Map<Long, Integer> covered = new HashMap<>();
        for (int e = 0; e < state.employeeCount(); e++) {
            if (state.brandAt(e, d) != brandId) {
                continue;
            }
            List<Long> credited = state.isRelief(e, d)
                    ? assignments.openCoverableProcesses(state.employeeId(e), brandId, day, grid)
                    : assignments.openAssignedProcesses(state.employeeId(e), brandId, day, grid);
            for (long bp : credited) {
                covered.merge(bp, 1, Integer::sum);
            }
        }
        return covered;
    }

    private int pick(RosterState state, int d, LocalDate day, long brandId,
            Map<Long, Integer> covered) {
        int best = -1;
        int bestCredit = 0;
        int bestWeekend = Integer.MAX_VALUE;
        for (int e = 0; e < state.employeeCount(); e++) {
            if (!state.isAvailable(e, d) || state.wouldExceedRun(e, d)) {
                continue;
            }
            if (!state.canServeBrandThroughEligibility(e, brandId, day)) {
                continue;
            }
            int credit = 0;
            for (long bp : assignments.openCoverableProcesses(state.employeeId(e), brandId, day, grid)) {
                if (covered.getOrDefault(bp, 0) < grid.required(bp, day)) {
                    credit++;
                }
            }
            if (credit <= 0) {
                continue;
            }
            int weekend = state.weekendShifts(e);
            if (credit > bestCredit || (credit == bestCredit && weekend < bestWeekend)) {
                best = e;
                bestCredit = credit;
                bestWeekend = weekend;
            }
        }
        return best;
    }
}
