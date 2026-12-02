package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The one definition of what an employee's off entitlement is, used by the placer,
 * scorer, validator and feasibility report.
 *
 * Two rules are separate on purpose:
 *
 *  - the rest rule: no run longer than six working days; every non-working day breaks
 *    a run;
 *  - the weekly entitlement: a WEEKLY_OFF or a regular calendar-closed weekday credits
 *    it; a public holiday and leave do not.
 *
 * ROLLING_7 is enforced by the rest rule plus extra policy offs. ONE_PER_ISO_WEEK is
 * enforced per ISO week, with the previous month's credits seeding the boundary week.
 */
public final class OffPolicy {

    public record WeekRequirement(String isoWeek, int required, int credited, int missing) {
    }

    private final EngineInput input;
    private final DemandGrid grid;
    private final AssignmentIndex assignments;
    private final List<LocalDate> days;

    public OffPolicy(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.assignments = new AssignmentIndex(input);
        this.days = grid.days();
    }

    /** True when the employee could work: an assigned process is open and they are not blocked. */
    public boolean[] schedulable(EngineInput.EmployeeDef employee, AvailabilityIndex availability) {
        boolean[] out = new boolean[days.size()];
        for (int d = 0; d < days.size(); d++) {
            LocalDate day = days.get(d);
            out[d] = !availability.isBlocked(employee.id(), day, days)
                    && grid.hasOpenAssignedProcess(employee.id(), day);
        }
        return out;
    }

    /**
     * Days that credit the weekly entitlement without being a WEEKLY_OFF. Only a regular
     * calendar-closed weekday qualifies; a holiday or a leave day never does.
     */
    public boolean[] closedCredits(EngineInput.EmployeeDef employee, AvailabilityIndex availability) {
        boolean[] out = new boolean[days.size()];
        for (int d = 0; d < days.size(); d++) {
            LocalDate day = days.get(d);
            out[d] = !availability.isBlocked(employee.id(), day, days)
                    && assignments.hasAnyAssignment(employee.id())
                    && !grid.hasOpenAssignedProcess(employee.id(), day)
                    && !grid.isHolidayForEmployee(employee.id(), day);
        }
        return out;
    }

    /** How many offs this employee must be given inside the month. */
    public int requiredOffs(EngineInput.EmployeeDef employee, AvailabilityIndex availability) {
        if (!assignments.hasAnyAssignment(employee.id())) {
            return 0;
        }
        boolean[] schedulable = schedulable(employee, availability);
        int restMinimum = RestRules.restMinimum(input.carryFor(employee.id()), schedulable);
        if (employee.rule() == EngineInput.WeeklyOffRule.ONE_PER_ISO_WEEK) {
            int weekNeed = 0;
            for (WeekRequirement week : requirements(employee, availability)) {
                weekNeed += week.missing();
            }
            return Math.max(restMinimum, weekNeed);
        }
        int schedulableDays = 0;
        for (boolean s : schedulable) {
            if (s) {
                schedulableDays++;
            }
        }
        int extra = (schedulableDays / 7) * Math.max(0, employee.offsPerWeek() - 1);
        return restMinimum + extra;
    }

    /**
     * Per-ISO-week requirement before any WEEKLY_OFF is placed. The first week is seeded
     * with credits carried from the previous month.
     */
    public List<WeekRequirement> requirements(EngineInput.EmployeeDef employee,
            AvailabilityIndex availability) {
        boolean[] closed = closedCredits(employee, availability);
        Map<String, int[]> byWeek = new LinkedHashMap<>();
        for (int d = 0; d < days.size(); d++) {
            String key = RestRules.isoWeekKey(days.get(d));
            int[] counts = byWeek.computeIfAbsent(key, k -> new int[2]);
            counts[0] = employee.offsPerWeek();
            if (closed[d]) {
                counts[1]++;
            }
            if (d == 0) {
                counts[1] += input.boundaryCreditsFor(employee.id());
            }
        }
        List<WeekRequirement> out = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : byWeek.entrySet()) {
            int required = entry.getValue()[0];
            int credited = entry.getValue()[1];
            out.add(new WeekRequirement(entry.getKey(), required, credited,
                    Math.max(0, required - credited)));
        }
        return out;
    }

    /** Weekly-off counts per ISO week after placement, for the validator and repair. */
    public List<WeekRequirement> requirements(EngineInput.EmployeeDef employee,
            AvailabilityIndex availability, Map<String, Integer> weeklyOffsByWeek) {
        boolean[] closed = closedCredits(employee, availability);
        Map<String, int[]> byWeek = new LinkedHashMap<>();
        for (int d = 0; d < days.size(); d++) {
            String key = RestRules.isoWeekKey(days.get(d));
            int[] counts = byWeek.computeIfAbsent(key, k -> new int[2]);
            counts[0] = employee.offsPerWeek();
            if (closed[d]) {
                counts[1]++;
            }
            if (d == 0) {
                counts[1] += input.boundaryCreditsFor(employee.id());
            }
        }
        for (Map.Entry<String, Integer> entry : weeklyOffsByWeek.entrySet()) {
            int[] counts = byWeek.get(entry.getKey());
            if (counts != null) {
                counts[1] += entry.getValue();
            }
        }
        List<WeekRequirement> out = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : byWeek.entrySet()) {
            int required = entry.getValue()[0];
            int credited = entry.getValue()[1];
            out.add(new WeekRequirement(entry.getKey(), required, credited,
                    Math.max(0, required - credited)));
        }
        return out;
    }

    /** True when the day is a preferred off day the employee would be happy to take. */
    public boolean isPreferred(EngineInput.EmployeeDef employee, LocalDate day) {
        return employee.preferredOffDays().contains(day.getDayOfWeek());
    }

    /** True when a miss should be counted. FLEXIBLE has no preference at all. */
    public boolean countsPreferenceMiss(EngineInput.EmployeeDef employee, LocalDate day) {
        return employee.preference() == EngineInput.OffPreference.PREFERRED
                && !isPreferred(employee, day);
    }

    /** True when the employee's preference is a hard rule the placer must try to honour. */
    public boolean isFixed(EngineInput.EmployeeDef employee) {
        return employee.preference() == EngineInput.OffPreference.FIXED;
    }

    /** The first ISO week of the month, used when carrying boundary credits forward. */
    public static String firstIsoWeek(YearMonth month) {
        return RestRules.isoWeekKey(month.atDay(1));
    }
}
