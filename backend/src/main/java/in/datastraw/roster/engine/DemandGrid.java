package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Phase 0. Expands every brand-process calendar into a required-headcount grid.
 *
 * required[bp][d] = 0   if the brand-process is closed on d
 *                 = coverage_override ?? min_headcount  otherwise
 */
public final class DemandGrid {

    private final EngineInput input;
    private final List<LocalDate> days;
    private final Map<LocalDate, Integer> dayIndex = new HashMap<>();
    private final Map<Long, int[]> required = new HashMap<>();
    private final Map<Long, EngineInput.BrandProcessDef> byId = new HashMap<>();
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
}
