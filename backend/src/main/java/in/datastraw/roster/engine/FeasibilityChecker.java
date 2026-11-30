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
 * Runs before generation and answers one question: how many brand-days cannot be
 * covered, no matter how clever the scheduler is?
 *
 * required(brand) = sum over days of max(min_headcount) across the brand's processes
 * capacity(brand) = sum over assigned employees of workDays(employee)
 * gap(brand)      = max(0, required(brand) - capacity(brand))
 *
 * Capacity is deliberately counted once per brand and once per employee: an employee
 * shared by two brands is counted in both, and a multi-process employee is not counted
 * once per process. Both choices over-estimate capacity, so the resulting gap is a valid
 * LOWER bound on uncovered slots - it can under-report a gap but never invent one.
 *
 * allocation_pct is not a capacity input any more. A 20% share is a planning label, not
 * a physical limit, and treating it as one is what made "structurally infeasible" fire
 * on brands that were in fact staffed.
 */
public final class FeasibilityChecker {

    public record BrandGap(
            long brandId,
            int requiredSlots,
            int capacitySlots,
            int gapLowerBound,
            int assignedPeople,
            boolean structurallyInfeasible) {
    }

    public record Result(int gapLowerBound, List<BrandGap> perBrand, List<String> warnings) {
    }

    private final EngineInput input;
    private final DemandGrid grid;
    private final Map<Long, List<EngineInput.AssignmentDef>> byBrand = new HashMap<>();

    public FeasibilityChecker(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        for (EngineInput.AssignmentDef a : input.assignments()) {
            Long brand = grid.brandOf(a.brandProcessId());
            if (brand != null) {
                byBrand.computeIfAbsent(brand, k -> new ArrayList<>()).add(a);
            }
        }
    }

    public Result check() {
        LocalDate first = grid.days().get(0);
        LocalDate last = grid.days().get(grid.days().size() - 1);
        List<BrandGap> gaps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int total = 0;

        for (long brandId : grid.brandIdsByPriority()) {
            int requiredSlots = grid.requiredBrandTotal(brandId);
            Set<Long> people = new HashSet<>();
            int capacity = 0;

            for (EngineInput.AssignmentDef a : byBrand.getOrDefault(brandId, List.of())) {
                if (!overlapsMonth(a, first, last)) {
                    continue;
                }
                EngineInput.EmployeeDef employee = employee(a.employeeId());
                if (employee == null || !people.add(employee.id())) {
                    continue;
                }
                capacity += workDays(employee, grid.days());
            }

            int gap = Math.max(0, requiredSlots - capacity);
            total += gap;
            boolean structural = requiredSlots > 0 && gap > 0;

            gaps.add(new BrandGap(brandId, requiredSlots, capacity, gap,
                    people.size(), structural));

            if (people.isEmpty() && requiredSlots > 0) {
                warnings.add("Brand " + brandId + " has no assignee but requires "
                        + requiredSlots + " brand-days this month.");
            } else if (structural) {
                warnings.add("Brand " + brandId + ": " + requiredSlots
                        + " brand-days required, " + capacity
                        + " available - structurally infeasible.");
            }
        }

        for (EngineInput.EmployeeDef employee : input.employees()) {
            int allocation = input.assignments().stream()
                    .filter(a -> a.employeeId() == employee.id())
                    .filter(a -> overlapsMonth(a, first, last))
                    .mapToInt(EngineInput.AssignmentDef::allocationPct)
                    .sum();
            if (allocation > 100) {
                warnings.add(employee.name() + " is allocated " + allocation
                        + "% across assignments; allocation is a planning label, not capacity.");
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
     *
     * ROLLING_7 needs floor(schedulableDays/7): 31 working days need four offs, not
     * five, because four offs can split the month into runs of at most six working days.
     * A Mon-Sat employee has 26 schedulable days and therefore needs three offs, which
     * can land on the Sundays the client calendar already closes. ONE_PER_ISO_WEEK counts
     * every ISO week the month touches, which is the calendar-based variant.
     */
    public int forcedOffs(EngineInput.EmployeeDef employee, List<LocalDate> days) {
        if (employee.rule() == EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK) {
            return isoWeeks(days) * employee.offsPerWeek();
        }
        int schedulable = grid.schedulableDays(employee.id());
        return (schedulable / 7) * employee.offsPerWeek();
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
}
