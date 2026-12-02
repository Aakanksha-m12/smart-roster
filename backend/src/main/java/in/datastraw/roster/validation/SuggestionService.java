package in.datastraw.roster.validation;

import in.datastraw.roster.engine.AssignmentIndex;
import in.datastraw.roster.engine.AvailabilityIndex;
import in.datastraw.roster.engine.CoverageCounter;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RestRules;
import in.datastraw.roster.engine.RosterPlan;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Proposes who could cover a gap.
 *
 * A candidate may be assigned to the process or merely eligible through
 * employee_eligibility (trained/bench/Flex). They must not be on leave or blocked, must
 * not already be working that day, and must not be pushed into a seventh consecutive
 * working day. Assigned people rank ahead of trained backups, and people who are free
 * rank ahead of people whose weekly off would have to be swapped. The label says which
 * kind of backup it is, so "qualified backup" is never confused with "assigned".
 */
public final class SuggestionService {

    /** Backwards-compatible entry point used by callers that only have cells. */
    public Optional<String> suggest(EngineInput input, List<RosterPlan.Cell> cells,
            long brandProcessId, LocalDate day) {
        DemandGrid grid = new DemandGrid(input);
        Map<Long, Map<LocalDate, Integer>> covered = CoverageCounter.count(input, grid, cells);
        int have = CoverageCounter.covered(covered, brandProcessId, day);
        return suggest(input, grid, cells, covered, brandProcessId, day,
                grid.required(brandProcessId, day), have);
    }

    /** Exact entry point: uses the cells to know who is already working that day. */
    public Optional<String> suggest(EngineInput input, DemandGrid grid, List<RosterPlan.Cell> cells,
            Map<Long, Map<LocalDate, Integer>> covered, long brandProcessId, LocalDate day,
            int required, int have) {
        EngineInput.BrandProcessDef bp = grid.brandProcess(brandProcessId);
        if (bp == null) {
            return Optional.empty();
        }
        AssignmentIndex assignments = new AssignmentIndex(input);
        AvailabilityIndex availability = new AvailabilityIndex(input, grid.days());
        Set<Long> workingToday = new HashSet<>();
        Set<Long> restingToday = new HashSet<>();
        Map<Long, Set<LocalDate>> workedDays = new HashMap<>();
        for (RosterPlan.Cell cell : cells) {
            if (cell.status() == DayStatus.WORKING) {
                workedDays.computeIfAbsent(cell.employeeId(), k -> new HashSet<>()).add(cell.day());
                if (cell.day().equals(day)) {
                    workingToday.add(cell.employeeId());
                }
            } else if (cell.status() == DayStatus.WEEKLY_OFF && cell.day().equals(day)) {
                restingToday.add(cell.employeeId());
            }
        }

        List<Candidate> freeAssigned = new ArrayList<>();
        List<Candidate> freeTrained = new ArrayList<>();
        List<Candidate> restingAssigned = new ArrayList<>();
        List<Candidate> restingTrained = new ArrayList<>();

        for (EngineInput.EmployeeDef employee : input.employees()) {
            if (availability.isBlocked(employee.id(), day, grid.days())
                    || workingToday.contains(employee.id())) {
                continue;
            }
            boolean assigned = assignments.assignedTo(employee.id(), brandProcessId, day);
            boolean trained = assignments.eligibleForProcess(employee.id(), bp.processId());
            if (!assigned && !trained) {
                continue;
            }
            if (streakBefore(input, employee.id(), workedDays.get(employee.id()), day)
                    >= RestRules.MAX_CONSECUTIVE_DAYS) {
                continue;
            }
            Candidate candidate = new Candidate(employee, assigned,
                    restingToday.contains(employee.id()));
            if (restingToday.contains(employee.id())) {
                (assigned ? restingAssigned : restingTrained).add(candidate);
            } else {
                (assigned ? freeAssigned : freeTrained).add(candidate);
            }
        }

        List<String> names = new ArrayList<>();
        int missing = Math.max(1, required - have);
        for (Candidate candidate : firstNonEmpty(freeAssigned, freeTrained, restingAssigned, restingTrained)) {
            if (names.size() >= missing) {
                break;
            }
            names.add(candidate.label());
        }
        return names.isEmpty() ? Optional.empty() : Optional.of(String.join(", ", names));
    }

    private int streakBefore(EngineInput input, long employeeId, Set<LocalDate> worked, LocalDate day) {
        if (worked == null) {
            return 0;
        }
        int run = 0;
        LocalDate cursor = day.minusDays(1);
        while (worked.contains(cursor)) {
            run++;
            cursor = cursor.minusDays(1);
        }
        if (cursor.isBefore(YearMonth.from(day).atDay(1))) {
            run += input.carryFor(employeeId);
        }
        return run;
    }

    @SafeVarargs
    private static List<Candidate> firstNonEmpty(List<Candidate>... groups) {
        List<Candidate> out = new ArrayList<>();
        for (List<Candidate> group : groups) {
            group.sort(Comparator.comparingLong(c -> c.employee().id()));
            out.addAll(group);
        }
        return out;
    }

    private record Candidate(EngineInput.EmployeeDef employee, boolean assigned, boolean resting) {
        String label() {
            if (assigned) {
                return resting
                        ? employee.name() + " (on weekly off - needs a swap)"
                        : employee.name();
            }
            return resting
                    ? employee.name() + " (trained backup, on weekly off - needs a swap)"
                    : employee.name() + " (trained backup)";
        }
    }
}
