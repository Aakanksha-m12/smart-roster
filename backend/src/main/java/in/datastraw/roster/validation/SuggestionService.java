package in.datastraw.roster.validation;

import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterPlan;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Proposes who could cover a gap: somebody with an active assignment for that
 * brand-process who is not already working that day and is not on leave or blocked.
 *
 * Suggestions are ordered by employee id, so the same gap always produces the same
 * name - a suggestion that changes between runs is worse than no suggestion.
 */
public final class SuggestionService {

    public Optional<String> suggest(EngineInput input, List<RosterPlan.Cell> cells,
            long brandProcessId, LocalDate day) {
        Set<Long> busy = new HashSet<>();
        for (RosterPlan.Cell cell : cells) {
            if (cell.day().equals(day) && !cell.off()) {
                busy.add(cell.employeeId());
            }
        }

        for (EngineInput.EmployeeDef employee : input.employees()) {
            if (busy.contains(employee.id())) {
                continue;
            }
            if (isBlocked(input, employee.id(), day)) {
                continue;
            }
            if (!canServe(input, employee.id(), brandProcessId, day)) {
                continue;
            }
            return Optional.of(employee.name());
        }
        return Optional.empty();
    }

    private boolean isBlocked(EngineInput input, long employeeId, LocalDate day) {
        return input.leaves().stream()
                        .anyMatch(l -> l.employeeId() == employeeId && l.covers(day))
                || input.blocks().stream()
                        .anyMatch(b -> b.employeeId() == employeeId && b.covers(day));
    }

    private boolean canServe(EngineInput input, long employeeId, long brandProcessId, LocalDate day) {
        return input.assignments().stream().anyMatch(a -> a.employeeId() == employeeId
                && a.brandProcessId() == brandProcessId
                && a.activeOn(day));
    }
}
