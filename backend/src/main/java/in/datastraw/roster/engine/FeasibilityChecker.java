package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs before generation and answers one question: how many slots cannot be covered,
 * no matter how clever the scheduler is?
 *
 * The brand-level gap is a conservative capacity floor:
 *
 *   required(brand) = sum over days of max(min_headcount) across the brand's processes
 *   capacity(brand) = sum over people who can serve the brand of workDays(person)
 *   gap(brand)      = max(0, required(brand) - capacity(brand))
 *
 * The per-process/day report is the useful one: it checks qualified, unblocked people
 * against required headcount and states the cause - leave, holiday, a sole owner on a
 * weekly off, or simply too few trained people. Every gap carries a reason.
 *
 * allocation_pct is a planning label, not capacity; employment_type does not change it.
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

    public record ProcessGap(
            LocalDate day,
            long brandId,
            long brandProcessId,
            int required,
            int eligible,
            int available,
            String reason) {
    }

    public record Result(int gapLowerBound, List<BrandGap> perBrand, List<String> warnings,
            List<ProcessGap> processGaps) {
    }

    private final EngineInput input;
    private final DemandGrid grid;
    private final AssignmentIndex assignments;
    private final AvailabilityIndex availability;
    private final OffPolicy policy;
    private final Map<Long, List<EngineInput.AssignmentDef>> byBrand = new HashMap<>();

    public FeasibilityChecker(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.assignments = new AssignmentIndex(input);
        this.availability = new AvailabilityIndex(input, grid.days());
        this.policy = new OffPolicy(input, grid);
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
        List<ProcessGap> processGaps = perProcessGaps();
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

            // Qualified people who are not assigned still make the floor more honest.
            for (EngineInput.BrandProcessDef bp : assignments.processesOfBrand(brandId)) {
                for (EngineInput.EligibilityDef eligible : input.eligibility()) {
                    if (eligible.processId() != bp.processId()
                            || !countsAsCoverage(eligible.level())) {
                        continue;
                    }
                    EngineInput.EmployeeDef employee = employee(eligible.employeeId());
                    if (employee != null && people.add(employee.id())) {
                        capacity += workDays(employee, grid.days());
                    }
                }
            }

            int gap = Math.max(0, requiredSlots - capacity);
            total += gap;
            boolean structural = requiredSlots > 0 && gap > 0;

            gaps.add(new BrandGap(brandId, requiredSlots, capacity, gap,
                    people.size(), structural));

            if (people.isEmpty() && requiredSlots > 0) {
                warnings.add(brandLabel(brandId) + " has no assignee but requires "
                        + requiredSlots + " brand-days this month.");
            } else if (structural) {
                warnings.add(brandLabel(brandId) + ": " + requiredSlots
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

        for (ProcessGap gap : processGaps) {
            warnings.add("Brand-process " + gap.brandProcessId() + " on " + gap.day()
                    + ": needs " + gap.required() + ", " + gap.available()
                    + " available - " + gap.reason());
        }

        return new Result(total, List.copyOf(gaps), List.copyOf(warnings),
                List.copyOf(processGaps));
    }

    /** Per process/day: qualified and unblocked people against required headcount. */
    private List<ProcessGap> perProcessGaps() {
        List<ProcessGap> out = new ArrayList<>();
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            for (LocalDate day : grid.days()) {
                int required = grid.required(bp.id(), day);
                if (required <= 0) {
                    continue;
                }
                int eligible = 0;
                int available = 0;
                int onLeave = 0;
                for (EngineInput.EmployeeDef employee : input.employees()) {
                    if (!assignments.assignedTo(employee.id(), bp.id(), day)
                            && !assignments.eligibleForProcess(employee.id(), bp.processId())) {
                        continue;
                    }
                    eligible++;
                    AvailabilityIndex.Reason reason = availability.reason(employee.id(), day, grid.days());
                    if (reason == AvailabilityIndex.Reason.AVAILABLE) {
                        available++;
                    } else if (reason == AvailabilityIndex.Reason.LEAVE) {
                        onLeave++;
                    }
                }
                if (available >= required) {
                    continue;
                }
                String cause;
                if (eligible == 0) {
                    cause = "nobody is trained for this process";
                } else if (available == 0) {
                    cause = onLeave > 0 ? "every qualified person is on leave or unavailable"
                            : "every qualified person is on a weekly off or unavailable";
                } else {
                    cause = (eligible == 1 ? "the sole owner is unavailable"
                            : (eligible - available) + " qualified person(s) unavailable")
                            + (onLeave > 0 ? " (leave)" : "");
                }
                out.add(new ProcessGap(day, bp.brandId(), bp.id(), required, eligible, available, cause));
            }
        }
        return out;
    }

    /** Days this employee can actually work: month minus leave, blocks and forced weekly offs. */
    public int workDays(EngineInput.EmployeeDef employee, List<LocalDate> days) {
        int unavailable = 0;
        for (LocalDate d : days) {
            if (availability.isBlocked(employee.id(), d, days)) {
                unavailable++;
            }
        }
        int forced = forcedOffs(employee, days);
        return Math.max(0, days.size() - unavailable - forced);
    }

    /**
     * How many offs the rule forces inside this month.
     *
     * Delegates to {@link OffPolicy}: ROLLING_7 uses the exact rest minimum (including
     * carry); ONE_PER_ISO_WEEK counts each ISO week the month touches, with the boundary
     * week seeded by the previous month's credits.
     */
    public int forcedOffs(EngineInput.EmployeeDef employee, List<LocalDate> days) {
        return policy.requiredOffs(employee, availability);
    }

    private EngineInput.EmployeeDef employee(long id) {
        return input.employees().stream().filter(e -> e.id() == id).findFirst().orElse(null);
    }

    private static boolean overlapsMonth(EngineInput.AssignmentDef a, LocalDate first, LocalDate last) {
        boolean startsBeforeEnd = !a.effectiveFrom().isAfter(last);
        boolean endsAfterStart = a.effectiveTo() == null || !a.effectiveTo().isBefore(first);
        return startsBeforeEnd && endsAfterStart;
    }

    /** SHADOW observes; only PRIMARY and TRAINED provide independent capacity. */
    private static boolean countsAsCoverage(String level) {
        return "PRIMARY".equalsIgnoreCase(level) || "TRAINED".equalsIgnoreCase(level);
    }

    private String brandLabel(long brandId) {
        for (EngineInput.BrandProcessDef bp : assignments.processesOfBrand(brandId)) {
            if (bp.brandName() != null && !bp.brandName().isBlank()) {
                return bp.brandName();
            }
        }
        return "Brand " + brandId;
    }
}
