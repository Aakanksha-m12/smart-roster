package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs before generation and answers one question: how many slots cannot be covered,
 * no matter how clever the scheduler is?
 *
 * capacity(bp) = sum over assigned employees of min(openDays(bp), workDays(employee))
 * gap(bp)      = max(0, requiredSlots(bp) - capacity(bp))
 *
 * workDays(employee) = daysInMonth - leaveDays - blockedDays - forcedOffs
 *
 * Because every employee can cover at most min(openDays, workDays) days of a
 * brand-process, the sum is an upper bound on capacity, so the gap is a valid
 * lower bound on uncovered slots. Unlike a global "sum of demand minus sum of
 * capacity", it cannot report zero while a specific process is starved.
 */
public final class FeasibilityChecker {

    private static final int WORKING_DAYS_PER_WEEK = 6;

    public record BpGap(
            long brandProcessId,
            int requiredSlots,
            int capacitySlots,
            int gapLowerBound,
            double fteRequired,
            double fteAssigned,
            int assignedPeople,
            boolean structurallyInfeasible) {
    }

    public record Result(int gapLowerBound, List<BpGap> perBrandProcess, List<String> warnings) {
    }

    private final EngineInput input;
    private final DemandGrid grid;
    private final Map<Long, List<EngineInput.AssignmentDef>> byBrandProcess = new HashMap<>();

    public FeasibilityChecker(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        for (EngineInput.AssignmentDef a : input.assignments()) {
            byBrandProcess.computeIfAbsent(a.brandProcessId(), k -> new ArrayList<>()).add(a);
        }
    }

    public Result check() {
        List<LocalDate> days = grid.days();
        LocalDate first = days.get(0);
        LocalDate last = days.get(days.size() - 1);
        List<BpGap> gaps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int total = 0;

        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            int requiredSlots = grid.requiredTotal(bp.id());
            int openDays = grid.openDays(bp.id());

            int capacity = 0;
            int people = 0;
            double fteAssigned = 0.0;

            for (EngineInput.AssignmentDef a : byBrandProcess.getOrDefault(bp.id(), List.of())) {
                if (!overlapsMonth(a, first, last)) {
                    continue;
                }
                EngineInput.EmployeeDef employee = employee(a.employeeId());
                if (employee == null) {
                    continue;
                }
                people++;
                fteAssigned += a.allocationPct() / 100.0;
                capacity += Math.min(openDays, workDays(employee, days));
            }

            int gap = Math.max(0, requiredSlots - capacity);
            total += gap;

            double fteRequired = (double) bp.minHeadcount() * bp.operatingDaysPerWeek()
                    / WORKING_DAYS_PER_WEEK;
            boolean structural = fteAssigned + 1e-9 < fteRequired;

            gaps.add(new BpGap(bp.id(), requiredSlots, capacity, gap,
                    round(fteRequired), round(fteAssigned), people, structural));

            if (people == 0 && requiredSlots > 0) {
                warnings.add("Brand-process " + bp.id() + " has no assignee but requires "
                        + requiredSlots + " person-days this month.");
            } else if (structural) {
                warnings.add("Brand-process " + bp.id() + ": " + round(fteRequired)
                        + " FTE required, " + round(fteAssigned) + " assigned - structurally infeasible.");
            }
        }

        return new Result(total, List.copyOf(gaps), List.copyOf(warnings));
    }

    /** Days this employee can actually work: month minus leave, blocks and forced weekly offs. */
    public int workDays(EngineInput.EmployeeDef employee, List<LocalDate> days) {
        int unavailable = 0;
        for (LocalDate d : days) {
            boolean leave = input.leaves().stream()
                    .anyMatch(l -> l.employeeId() == employee.id() && l.covers(d));
            boolean blocked = input.blocks().stream()
                    .anyMatch(b -> b.employeeId() == employee.id() && b.covers(d));
            if (leave || blocked) {
                unavailable++;
            }
        }
        int forced = forcedOffs(employee, days);
        return Math.max(0, days.size() - unavailable - forced);
    }

    /**
     * How many offs the rule forces inside this month.
     * ROLLING_7 needs one off per seven days, rounded up, which matches the number of
     * Sundays a Sunday-preference employee takes in a 31-day month.
     */
    public int forcedOffs(EngineInput.EmployeeDef employee, List<LocalDate> days) {
        if (employee.rule() == EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK) {
            return isoWeeks(days) * employee.offsPerWeek();
        }
        return (int) Math.ceil(days.size() / 7.0) * employee.offsPerWeek();
    }

    private static int isoWeeks(List<LocalDate> days) {
        Set<String> weeks = new HashSet<>();
        for (LocalDate d : days) {
            int week = d.get(WeekFields.ISO.weekOfWeekBasedYear());
            int year = d.get(WeekFields.ISO.weekBasedYear());
            weeks.add(year + "-" + week);
        }
        return weeks.size();
    }

    private EngineInput.EmployeeDef employee(long id) {
        return input.employees().stream().filter(e -> e.id() == id).findFirst().orElse(null);
    }

    private static boolean overlapsMonth(EngineInput.AssignmentDef a, LocalDate first, LocalDate last) {
        boolean startsBeforeEnd = !a.effectiveFrom().isAfter(last);
        boolean endsAfterStart = a.effectiveTo() == null || !a.effectiveTo().isBefore(first);
        return startsBeforeEnd && endsAfterStart;
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
