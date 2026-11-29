package in.datastraw.roster.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;

/**
 * Pure input to the scheduling engine: no Spring, no JPA, no framework types.
 * Everything the engine needs is here, so it can be tested without a container.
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
        long seed) {

    public EngineInput {
        brandProcesses = List.copyOf(brandProcesses);
        employees = List.copyOf(employees);
        assignments = List.copyOf(assignments);
        leaves = List.copyOf(leaves);
        holidays = List.copyOf(holidays);
        overrides = List.copyOf(overrides);
        blocks = List.copyOf(blocks);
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

    /** A brand-process owns its calendar and its minimum headcount. */
    public record BrandProcessDef(
            long id,
            long brandId,
            long processId,
            int weekdayMask,
            boolean worksOnPublicHoliday,
            int minHeadcount,
            int priority) {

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
            boolean flexible) {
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

    public record BlockDef(long employeeId, LocalDate from, LocalDate to) {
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
            int offSpread) {

        public static ScoringWeights defaults() {
            return new ScoringWeights(10_000, 500, 200, 50, 20, 5, 1);
        }
    }
}
