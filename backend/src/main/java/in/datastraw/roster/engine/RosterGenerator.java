package in.datastraw.roster.engine;

/**
 * Phase 4. Orchestrates one month:
 *
 *   DemandGrid  ->  FeasibilityChecker  ->  OffPlacer  ->  DayAssigner  ->  LocalSearch
 *
 * The feasibility result travels with the plan, so the UI can show "9 slots cannot be
 * covered no matter what" next to the roster instead of pretending the gap is a bug.
 */
public final class RosterGenerator {

    private static final int DEFAULT_ITERATIONS = 2_000;

    public RosterPlan generate(EngineInput input) {
        return generate(input, DEFAULT_ITERATIONS);
    }

    public RosterPlan generate(EngineInput input, int iterations) {
        DemandGrid grid = new DemandGrid(input);
        FeasibilityChecker checker = new FeasibilityChecker(input, grid);
        FeasibilityChecker.Result feasibility = checker.check();

        RosterState state = RosterState.create(input, grid);
        new OffPlacer(input, grid, checker).place(state);
        new DayAssigner(input, grid).assign(state);
        new ReliefAssigner(input, grid).assign(state);

        RosterScorer scorer = new RosterScorer(input, grid);
        new LocalSearch(input, grid, scorer, input.seed(), iterations).improve(state);

        return new RosterPlan(input.month(), state.toCells(), scorer.score(state), feasibility);
    }
}
