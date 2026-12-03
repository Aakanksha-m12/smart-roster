package in.datastraw.roster.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure input to the scheduling engine: no Spring, no JPA, no framework types.
 * Everything the engine needs is here, so it can be tested without a container.
 *
 * trailingWorkingRun carries the rest rule across a month boundary: for each employee
 * who worked the final days of the previous month, how many consecutive days that run
 * is. boundaryRestCredits carries the weekly-off credits earned in the part of the
 * first ISO week that belongs to the previous month, so a month starting mid-week does
 * not demand a second off for a week that was already satisfied.
 */
public record EngineInput(
        YearMonth month,
        List<BrandProcessDef> brandProcesses,
        List<EmployeeDef> employees,
        List<AssignmentDef> assignments,
        List<LeaveDef> leaves,
        List<HolidayDef> holidays,
        List<OverrideDef> overrides,
        List<BlockDef> blocks,
        ScoringWeights weights,
        long seed,
        Map<Long, Integer> trailingWorkingRun,
        OffCaps offCaps,
        Map<Long, Integer> boundaryRestCredits,
        List<EligibilityDef> eligibility) {

    /** The rest rule is six consecutive working days, so a carried run never needs to be longer. */
    public static final int MAX_CONSECUTIVE_DAYS = RestRules.MAX_CONSECUTIVE_DAYS;

    public EngineInput {
        brandProcesses = List.copyOf(brandProcesses);
        employees = List.copyOf(employees);
        assignments = List.copyOf(assignments);
        leaves = List.copyOf(leaves);
        holidays = List.copyOf(holidays);
        overrides = List.copyOf(overrides);
        blocks = List.copyOf(blocks);
        trailingWorkingRun = Map.copyOf(trailingWorkingRun);
        offCaps = offCaps == null ? OffCaps.defaults() : offCaps;
        boundaryRestCredits = Map.copyOf(boundaryRestCredits);
        eligibility = List.copyOf(eligibility);
    }

    /**
     * A month with no carried-over run. Kept so every existing caller and unit test
     * stays source-compatible; the engine treats a missing entry exactly like zero.
     */
    public EngineInput(YearMonth month, List<BrandProcessDef> brandProcesses,
            List<EmployeeDef> employees, List<AssignmentDef> assignments, List<LeaveDef> leaves,
            List<HolidayDef> holidays, List<OverrideDef> overrides, List<BlockDef> blocks,
            ScoringWeights weights, long seed) {
        this(month, brandProcesses, employees, assignments, leaves, holidays, overrides, blocks,
                weights, seed, Map.of(), OffCaps.defaults(), Map.of(), List.of());
    }

    /** Consecutive working days carried in from the previous month, clamped to the rest rule. */
    public EngineInput(YearMonth month, List<BrandProcessDef> brandProcesses,
            List<EmployeeDef> employees, List<AssignmentDef> assignments, List<LeaveDef> leaves,
            List<HolidayDef> holidays, List<OverrideDef> overrides, List<BlockDef> blocks,
            ScoringWeights weights, long seed, Map<Long, Integer> trailingWorkingRun) {
        this(month, brandProcesses, employees, assignments, leaves, holidays, overrides, blocks,
                weights, seed, trailingWorkingRun, OffCaps.defaults(), Map.of(), List.of());
    }

    /** Consecutive working days carried in from the previous month, clamped to the rest rule. */
    public int carryFor(long employeeId) {
        int run = trailingWorkingRun.getOrDefault(employeeId, 0);
        return Math.max(0, Math.min(MAX_CONSECUTIVE_DAYS, run));
    }

    /** Weekly-off credits earned in the previous month for the first ISO week. */
    public int boundaryCreditsFor(long employeeId) {
        return Math.max(0, boundaryRestCredits.getOrDefault(employeeId, 0));
    }

    public LocalDate firstDay() {
        return month.atDay(1);
    }

    public LocalDate lastDay() {
        return month.atEndOfMonth();
    }

    public List<LocalDate> days() {
        return firstDay().datesUntil(lastDay().plusDays(1)).toList();
    }

    public enum WeeklyOffRule { ROLLING_7, ONE_PER_ISO_WEEK }

    /** How strongly an employee's preferred off weekday is honoured. */
    public enum OffPreference {
        /** The placer must use a preferred day unless the rest rule or coverage forbids it. */
        FIXED,
        /** A soft preference: the placer tries, the scorer counts a miss. */
        PREFERRED,
        /** No preference at all; ignoring the preferred weekday is not a conflict. */
        FLEXIBLE
    }

    /**
     * A brand-process owns its calendar and its minimum headcount.
     *
     * brandName and processName are display-only. They travel with the engine input so
     * every conflict message can say "Aurelia / Customer Support" instead of leaking
     * database ids to an operations manager. They are deliberately excluded from the
     * scheduling decisions and from ConfigHasher.
     */
    public record BrandProcessDef(
            long id,
            long brandId,
            long processId,
            int weekdayMask,
            boolean worksOnPublicHoliday,
            int minHeadcount,
            int priority,
            String brandName,
            String processName) {

        /** Backwards-compatible constructor for tests and callers that only need ids. */
        public BrandProcessDef(long id, long brandId, long processId, int weekdayMask,
                boolean worksOnPublicHoliday, int minHeadcount, int priority) {
            this(id, brandId, processId, weekdayMask, worksOnPublicHoliday, minHeadcount,
                    priority, null, null);
        }

        /** Human label used in validation and conflict text. */
        public String label() {
            String brand = brandName == null || brandName.isBlank()
                    ? "Brand " + brandId : brandName;
            String process = processName == null || processName.isBlank()
                    ? "process " + processId : processName;
            return brand + " / " + process;
        }

        /** bit0 = Monday ... bit6 = Sunday */
        public boolean openOn(DayOfWeek dow) {
            return (weekdayMask & (1 << (dow.getValue() - 1))) != 0;
        }

        public int operatingDaysPerWeek() {
            return Integer.bitCount(weekdayMask);
        }
    }

    public record EmployeeDef(
            long id,
            String name,
            long podId,
            WeeklyOffRule rule,
            int offsPerWeek,
            Set<DayOfWeek> preferredOffDays,
            OffPreference preference) {

        public EmployeeDef {
            preferredOffDays = preferredOffDays == null
                    ? Set.of() : Set.copyOf(preferredOffDays);
            preference = preference == null ? OffPreference.FLEXIBLE : preference;
        }

        /** Backwards-compatible constructor: flexible means no preference is counted. */
        public EmployeeDef(long id, String name, long podId, WeeklyOffRule rule, int offsPerWeek,
                Set<DayOfWeek> preferredOffDays, boolean flexible) {
            this(id, name, podId, rule, offsPerWeek, preferredOffDays,
                    flexible ? OffPreference.FLEXIBLE : OffPreference.PREFERRED);
        }

        public boolean flexible() {
            return preference == OffPreference.FLEXIBLE;
        }

        public boolean fixed() {
            return preference == OffPreference.FIXED;
        }
    }

    public record AssignmentDef(
            long employeeId,
            long brandProcessId,
            int allocationPct,
            boolean primary,
            LocalDate effectiveFrom,
            LocalDate effectiveTo) {

        public boolean activeOn(LocalDate d) {
            return !d.isBefore(effectiveFrom) && (effectiveTo == null || !d.isAfter(effectiveTo));
        }
    }

    /** A trained or primary skill link that is not a monthly assignment. */
    public record EligibilityDef(long employeeId, long processId, String level) {
    }

    public record LeaveDef(long employeeId, LocalDate from, LocalDate to) {
        public boolean covers(LocalDate d) {
            return !d.isBefore(from) && !d.isAfter(to);
        }
    }

    public record HolidayDef(LocalDate day, Long brandId) {
        public boolean companyWide() {
            return brandId == null;
        }
    }

    public record OverrideDef(long brandProcessId, LocalDate day, int requiredHeadcount) {
    }

    public record BlockDef(long employeeId, LocalDate from, LocalDate to, String reason) {
        public BlockDef(long employeeId, LocalDate from, LocalDate to) {
            this(employeeId, from, to, null);
        }

        public boolean covers(LocalDate d) {
            return !d.isBefore(from) && !d.isAfter(to);
        }
    }

    /** All weights live here, so "why this roster?" can be explained from one class. */
    public record ScoringWeights(
            int uncovered,
            int underMin,
            int consecutive,
            int restGap,
            int preferenceMiss,
            int weekendImbalance,
            int offSpread,
            int offConcentration) {

        public ScoringWeights(int uncovered, int underMin, int consecutive, int restGap,
                int preferenceMiss, int weekendImbalance, int offSpread) {
            this(uncovered, underMin, consecutive, restGap, preferenceMiss, weekendImbalance,
                    offSpread, 3);
        }

        public static ScoringWeights defaults() {
            return new ScoringWeights(10_000, 500, 200, 50, 20, 5, 1, 3);
        }
    }
}
