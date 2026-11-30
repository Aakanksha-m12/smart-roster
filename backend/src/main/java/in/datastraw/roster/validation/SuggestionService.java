package in.datastraw.roster.validation;

import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterPlan;

import java.time.LocalDate;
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
 * A candidate must have an active assignment for the process, must not be on leave or
 * blocked, must not already be working that day, and must not be pushed into a seventh
 * consecutive working day. People who are free that day are ranked ahead of people whose
 * weekly off would have to be swapped, and the swap is said out loud rather than being
 * offered as if it were free. Ties fall back to employee id so the same gap always
 * produces the same name - a suggestion that changes between runs is worse than none.
 */
public final class SuggestionService {

    private static final int MAX_CONSECUTIVE = 6;

    public Optional<String> suggest(EngineInput input, List<RosterPlan.Cell> cells,
            long brandProcessId, LocalDate day) {
        Set<Long> working = new HashSet<>();
        Set<Long> resting = new HashSet<>();
        Map<Long, Set<LocalDate>> workedDays = new HashMap<>();
        for (RosterPlan.Cell cell : cells) {
            if (cell.status() == DayStatus.WORKING) {
                working.add(cell.employeeId());
                workedDays.computeIfAbsent(cell.employeeId(), k -> new HashSet<>()).add(cell.day());
            } else if (cell.status() == DayStatus.WEEKLY_OFF) {
                resting.add(cell.employeeId());
            }
        }

        List<EngineInput.EmployeeDef> free = new ArrayList<>();
        List<EngineInput.EmployeeDef> swap = new ArrayList<>();
        for (EngineInput.EmployeeDef employee : input.employees()) {
            if (working.contains(employee.id()) || isBlocked(input, employee.id(), day)) {
                continue;
            }
            if (!canServe(input, employee.id(), brandProcessId, day)) {
                continue;
            }
            if (streakBefore(workedDays.get(employee.id()), day) >= MAX_CONSECUTIVE) {
                continue;
            }
            if (resting.contains(employee.id())) {
                swap.add(employee);
            } else {
                free.add(employee);
            }
        }

        Comparator<EngineInput.EmployeeDef> byId = Comparator.comparingLong(EngineInput.EmployeeDef::id);
        if (!free.isEmpty()) {
            free.sort(byId);
            return Optional.of(free.get(0).name());
        }
        if (!swap.isEmpty()) {
            swap.sort(byId);
            return Optional.of(swap.get(0).name() + " (on weekly off - needs a swap)");
        }
        return Optional.empty();
    }

    private int streakBefore(Set<LocalDate> worked, LocalDate day) {
        if (worked == null) {
            return 0;
        }
        int run = 0;
        LocalDate cursor = day.minusDays(1);
        while (worked.contains(cursor)) {
            run++;
            cursor = cursor.minusDays(1);
        }
        return run;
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
