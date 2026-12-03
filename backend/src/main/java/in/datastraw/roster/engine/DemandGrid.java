package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Phase 0. Expands every brand-process calendar into a required-headcount grid.
 *
 * required[bp][d] = 0   if the brand-process is closed on d
 *                 = coverage_override ?? min_headcount  otherwise
 *
 * The grid also answers the brand-level question the engine actually schedules on: a
 * person works a BRAND for a day, and in doing so covers every open process of that
 * brand they are assigned to. So the demand of a brand on a day is the largest
 * headcount any one of its processes needs - not the sum, which would count the same
 * person once per process.
 */
public final class DemandGrid {

    private final EngineInput input;
    private final List<LocalDate> days;
    private final Map<LocalDate, Integer> dayIndex = new HashMap<>();
    private final Map<Long, int[]> required = new HashMap<>();
    private final Map<Long, EngineInput.BrandProcessDef> byId = new HashMap<>();
    private final Map<Long, Long> brandByProcess = new HashMap<>();
    private final Map<Long, List<EngineInput.BrandProcessDef>> byBrand = new LinkedHashMap<>();
    private final Map<Long, List<EngineInput.AssignmentDef>> assignmentsByEmployee = new HashMap<>();
    private final Set<LocalDate> companyHolidays = new HashSet<>();
    private final Map<Long, Set<LocalDate>> brandHolidays = new HashMap<>();
    private final Map<String, Integer> overrides = new HashMap<>();

    public DemandGrid(EngineInput input) {
        this.input = input;
        this.days = input.days();
        for (int i = 0; i < days.size(); i++) {
            dayIndex.put(days.get(i), i);
        }
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            byId.put(bp.id(), bp);
            brandByProcess.put(bp.id(), bp.brandId());
            byBrand.computeIfAbsent(bp.brandId(), k -> new ArrayList<>()).add(bp);
        }
        for (EngineInput.AssignmentDef assignment : input.assignments()) {
            assignmentsByEmployee
                    .computeIfAbsent(assignment.employeeId(), k -> new ArrayList<>())
                    .add(assignment);
        }
        indexHolidays();
        indexOverrides();
        build();
    }

    private void indexHolidays() {
        for (EngineInput.HolidayDef h : input.holidays()) {
            if (h.companyWide()) {
                companyHolidays.add(h.day());
            } else {
                brandHolidays.computeIfAbsent(h.brandId(), k -> new HashSet<>()).add(h.day());
            }
        }
    }

    private void indexOverrides() {
        for (EngineInput.OverrideDef o : input.overrides()) {
            overrides.put(key(o.brandProcessId(), o.day()), o.requiredHeadcount());
        }
    }

    private static String key(long bpId, LocalDate d) {
        return bpId + "|" + d;
    }

    private void build() {
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            int[] row = new int[days.size()];
            for (int i = 0; i < days.size(); i++) {
                LocalDate d = days.get(i);
                row[i] = isOpen(bp, d) ? requiredOn(bp, d) : 0;
            }
            required.put(bp.id(), row);
        }
    }

    public boolean isOpen(EngineInput.BrandProcessDef bp, LocalDate d) {
        if (!bp.openOn(d.getDayOfWeek())) {
            return false;
        }
        return bp.worksOnPublicHoliday() || !isHoliday(bp.brandId(), d);
    }

    public boolean isHoliday(long brandId, LocalDate d) {
        if (companyHolidays.contains(d)) {
            return true;
        }
        Set<LocalDate> scoped = brandHolidays.get(brandId);
        return scoped != null && scoped.contains(d);
    }

    /** True when a holiday applies to this brand on this day, whoever closes the doors. */
    public boolean holidayAppliesToBrand(long brandId, LocalDate d) {
        return isHoliday(brandId, d);
    }

    private int requiredOn(EngineInput.BrandProcessDef bp, LocalDate d) {
        Integer override = overrides.get(key(bp.id(), d));
        return override != null ? override : bp.minHeadcount();
    }

    public List<LocalDate> days() {
        return days;
    }

    public List<EngineInput.BrandProcessDef> brandProcesses() {
        return input.brandProcesses();
    }

    public EngineInput.BrandProcessDef brandProcess(long id) {
        return byId.get(id);
    }

    public int required(long brandProcessId, LocalDate d) {
        int[] row = required.get(brandProcessId);
        Integer idx = dayIndex.get(d);
        if (row == null || idx == null) {
            return 0;
        }
        return row[idx];
    }

    public int requiredTotal(long brandProcessId) {
        int[] row = required.get(brandProcessId);
        if (row == null) {
            return 0;
        }
        int sum = 0;
        for (int v : row) {
            sum += v;
        }
        return sum;
    }

    public int openDays(long brandProcessId) {
        int[] row = required.get(brandProcessId);
        if (row == null) {
            return 0;
        }
        int count = 0;
        for (int v : row) {
            if (v > 0) {
                count++;
            }
        }
        return count;
    }

    /** Every day of the month, in order - used by the generator and the scorer. */
    public List<Integer> requiredSeries(long brandProcessId) {
        int[] row = required.get(brandProcessId);
        if (row == null) {
            return List.of();
        }
        List<Integer> out = new ArrayList<>(row.length);
        for (int v : row) {
            out.add(v);
        }
        return out;
    }

    // ---------- brand-level view ----------

    /** Brands ordered by the urgency of their most urgent process, then by id. */
    public List<Long> brandIdsByPriority() {
        List<Long> ids = new ArrayList<>(byBrand.keySet());
        ids.sort(Comparator
                .comparingInt((Long brandId) -> byBrand.get(brandId).stream()
                        .mapToInt(EngineInput.BrandProcessDef::priority)
                        .min()
                        .orElse(Integer.MAX_VALUE))
                .thenComparingLong(Long::longValue));
        return ids;
    }

    public List<EngineInput.BrandProcessDef> brandProcesses(long brandId) {
        return byBrand.getOrDefault(brandId, List.of());
    }

    /** How many people the brand needs on a day: the busiest of its open processes. */
    public int requiredBrand(long brandId, LocalDate d) {
        int max = 0;
        for (EngineInput.BrandProcessDef bp : brandProcesses(brandId)) {
            max = Math.max(max, required(bp.id(), d));
        }
        return max;
    }

    public int requiredBrandTotal(long brandId) {
        int sum = 0;
        for (LocalDate d : days) {
            sum += requiredBrand(brandId, d);
        }
        return sum;
    }

    public int openBrandDays(long brandId) {
        int count = 0;
        for (LocalDate d : days) {
            if (requiredBrand(brandId, d) > 0) {
                count++;
            }
        }
        return count;
    }

    /** True when the employee has an active assignment to a process of this brand open that day. */
    public boolean canServeBrand(long employeeId, long brandId, LocalDate d) {
        for (EngineInput.BrandProcessDef bp : brandProcesses(brandId)) {
            if (required(bp.id(), d) > 0 && assigned(employeeId, bp.id(), d)) {
                return true;
            }
        }
        return false;
    }

    /** True when any process this employee is assigned to is open that day. */
    public boolean hasOpenAssignedProcess(long employeeId, LocalDate d) {
        for (EngineInput.AssignmentDef a : assignmentsByEmployee.getOrDefault(employeeId, List.of())) {
            if (a.activeOn(d) && required(a.brandProcessId(), d) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Days this employee could work at all, before leave and rest are considered. */
    public int schedulableDays(long employeeId) {
        int count = 0;
        for (LocalDate d : days) {
            if (hasOpenAssignedProcess(employeeId, d)) {
                count++;
            }
        }
        return count;
    }

    /**
     * The process to show in the cell when the employee works this brand: the open
     * process they are assigned to with the best priority, so the displayed process is
     * stable and meaningful rather than whichever slot happened to be filled first.
     */
    public EngineInput.BrandProcessDef displayProcess(long employeeId, long brandId, LocalDate d) {
        EngineInput.BrandProcessDef best = null;
        for (EngineInput.BrandProcessDef bp : brandProcesses(brandId)) {
            if (required(bp.id(), d) == 0 || !assigned(employeeId, bp.id(), d)) {
                continue;
            }
            if (best == null
                    || bp.priority() < best.priority()
                    || (bp.priority() == best.priority() && bp.id() < best.id())) {
                best = bp;
            }
        }
        return best;
    }

    private boolean assigned(long employeeId, long brandProcessId, LocalDate d) {
        for (EngineInput.AssignmentDef a : assignmentsByEmployee.getOrDefault(employeeId, List.of())) {
            if (a.brandProcessId() == brandProcessId && a.activeOn(d)) {
                return true;
            }
        }
        return false;
    }

    // ---------- brand-day crediting ----------

    /** The brand that owns a brand-process, or null when the id is unknown. */
    public Long brandOf(long brandProcessId) {
        return brandByProcess.get(brandProcessId);
    }

    public List<EngineInput.AssignmentDef> assignmentsOf(long employeeId) {
        return assignmentsByEmployee.getOrDefault(employeeId, List.of());
    }

    /**
     * The processes of this brand that the employee is assigned to AND that are open
     * that day. A person works a brand, not a process: every process in this list is
     * credited by the single brand-day.
     */
    public List<Long> openAssignedProcesses(long employeeId, long brandId, LocalDate d) {
        List<Long> out = new ArrayList<>(2);
        for (EngineInput.AssignmentDef a : assignmentsByEmployee.getOrDefault(employeeId, List.of())) {
            if (!a.activeOn(d)) {
                continue;
            }
            Long brand = brandByProcess.get(a.brandProcessId());
            if (brand != null && brand == brandId && required(a.brandProcessId(), d) > 0) {
                out.add(a.brandProcessId());
            }
        }
        return out;
    }

    public int openAssignedProcessCount(long employeeId, long brandId, LocalDate d) {
        return openAssignedProcesses(employeeId, brandId, d).size();
    }

    /** Brands for which this employee has an open assigned process on this day. */
    public java.util.Set<Long> openBrands(long employeeId, LocalDate d) {
        java.util.Set<Long> brands = new java.util.LinkedHashSet<>();
        for (EngineInput.AssignmentDef a : assignmentsByEmployee.getOrDefault(employeeId, List.of())) {
            if (!a.activeOn(d)) {
                continue;
            }
            Long brand = brandByProcess.get(a.brandProcessId());
            if (brand != null && required(a.brandProcessId(), d) > 0) {
                brands.add(brand);
            }
        }
        return brands;
    }

    /**
     * True only when a public holiday closed every process this employee could have
     * worked that weekday. A brand that stays open on holidays is still work, so the
     * day is not a holiday for the person serving it.
     */
    public boolean isHolidayForEmployee(long employeeId, LocalDate d) {
        boolean anyScheduledWeekday = false;
        for (EngineInput.AssignmentDef a : assignmentsByEmployee.getOrDefault(employeeId, List.of())) {
            if (!a.activeOn(d)) {
                continue;
            }
            EngineInput.BrandProcessDef bp = byId.get(a.brandProcessId());
            if (bp == null || !bp.openOn(d.getDayOfWeek())) {
                continue;
            }
            anyScheduledWeekday = true;
            if (isOpen(bp, d)) {
                return false;
            }
        }
        return anyScheduledWeekday;
    }

    /**
     * True when a public holiday applies to a brand the employee serves, whether or not
     * the brand closes. Comp-off is earned only when the person actually worked that
     * holiday, so callers pair this with a WORKING row and the brand that was worked.
     */
    public boolean holidayAppliesToEmployee(long employeeId, LocalDate d) {
        for (EngineInput.AssignmentDef a : assignmentsByEmployee.getOrDefault(employeeId, List.of())) {
            if (!a.activeOn(d)) {
                continue;
            }
            EngineInput.BrandProcessDef bp = byId.get(a.brandProcessId());
            if (bp != null && isHoliday(bp.brandId(), d)) {
                return true;
            }
        }
        return false;
    }
}
