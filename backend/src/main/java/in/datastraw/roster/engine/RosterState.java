package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mutable working copy of one month.
 *
 * Three independent facts per employee-day, which is why they are three arrays:
 *
 *   brand[e][d]     - the BRAND served that day, or 0 when none yet
 *   weeklyOff[e][d] - the rest day chosen by OffPlacer
 *   blocked[e][d]   - approved leave or an availability block
 *
 * A person works a brand, not a process. Working brand B credits every open process of
 * B the employee is assigned to, which is the whole reason a small team can cover a
 * multi-process brand. The display process is resolved only when the plan is written.
 *
 * "Off" and "not yet assigned" must never collapse into the same value: if they do,
 * the assigner happily fills a day that was just marked as somebody's weekly off.
 * Leave also does not count as a weekly off, so a roster cannot spend leave as rest.
 */
public final class RosterState {

    private final EngineInput input;
    private final DemandGrid grid;
    private final List<EngineInput.EmployeeDef> employees;
    private final List<LocalDate> days;
    private final Map<Long, List<EngineInput.AssignmentDef>> assignmentsByEmployee;
    private final long[][] brand;
    private final boolean[][] weeklyOff;
    private final boolean[][] blocked;
    private final boolean[][] onLeave;

    private RosterState(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.employees = List.copyOf(input.employees());
        this.days = List.copyOf(grid.days());
        this.assignmentsByEmployee = new HashMap<>();
        for (EngineInput.AssignmentDef a : input.assignments()) {
            assignmentsByEmployee.computeIfAbsent(a.employeeId(), k -> new ArrayList<>()).add(a);
        }
        this.brand = new long[employees.size()][days.size()];
        this.weeklyOff = new boolean[employees.size()][days.size()];
        this.blocked = new boolean[employees.size()][days.size()];
        this.onLeave = new boolean[employees.size()][days.size()];
    }

    public static RosterState create(EngineInput input, DemandGrid grid) {
        RosterState state = new RosterState(input, grid);
        state.markBlocked();
        return state;
    }

    private void markBlocked() {
        for (int e = 0; e < employees.size(); e++) {
            long employeeId = employees.get(e).id();
            for (int d = 0; d < days.size(); d++) {
                LocalDate day = days.get(d);
                boolean onLeave = input.leaves().stream()
                        .anyMatch(l -> l.employeeId() == employeeId && l.covers(day));
                boolean unavailable = input.blocks().stream()
                        .anyMatch(b -> b.employeeId() == employeeId && b.covers(day));
                blocked[e][d] = onLeave || unavailable;
                this.onLeave[e][d] = onLeave;
            }
        }
    }

    public DemandGrid grid() {
        return grid;
    }

    public int employeeCount() {
        return employees.size();
    }

    public int dayCount() {
        return days.size();
    }

    public List<LocalDate> days() {
        return days;
    }

    public LocalDate day(int d) {
        return days.get(d);
    }

    public EngineInput.EmployeeDef employee(int e) {
        return employees.get(e);
    }

    public long employeeId(int e) {
        return employees.get(e).id();
    }

    public long brandAt(int e, int d) {
        return brand[e][d];
    }

    public void setBrand(int e, int d, long brandId) {
        brand[e][d] = brandId;
    }

    public boolean isBlocked(int e, int d) {
        return blocked[e][d];
    }

    public boolean isOnLeave(int e, int d) {
        return onLeave[e][d];
    }

    public boolean isWeeklyOff(int e, int d) {
        return weeklyOff[e][d];
    }

    public void setWeeklyOff(int e, int d, boolean value) {
        weeklyOff[e][d] = value;
    }

    /** True when this employee-day can still take a brand: not blocked, not off, not taken. */
    public boolean isAvailable(int e, int d) {
        return !blocked[e][d] && !weeklyOff[e][d] && brand[e][d] == 0;
    }

    /** True when the employee has an open assigned process this day, before leave/rest. */
    public boolean isSchedulable(int e, int d) {
        return !blocked[e][d] && grid.hasOpenAssignedProcess(employeeId(e), days.get(d));
    }

    /** Weekly offs actually taken. Leave and blocks are excluded by construction. */
    public int offCount(int e) {
        int count = 0;
        for (int d = 0; d < days.size(); d++) {
            if (weeklyOff[e][d] && !blocked[e][d]) {
                count++;
            }
        }
        return count;
    }

    /** Consecutive working days immediately before day d. */
    public int streakBefore(int e, int d) {
        int run = 0;
        for (int i = d - 1; i >= 0 && brand[e][i] != 0; i--) {
            run++;
        }
        return run;
    }

    /** Longest run of consecutive working days for this employee. */
    public int longestRun(int e) {
        int run = 0;
        int longest = 0;
        for (int d = 0; d < days.size(); d++) {
            if (brand[e][d] != 0) {
                run++;
                longest = Math.max(longest, run);
            } else {
                run = 0;
            }
        }
        return longest;
    }

    public int weekendShifts(int e) {
        int count = 0;
        for (int d = 0; d < days.size(); d++) {
            if (brand[e][d] != 0 && isWeekend(days.get(d))) {
                count++;
            }
        }
        return count;
    }

    public int holidayShifts(int e) {
        int count = 0;
        for (int d = 0; d < days.size(); d++) {
            if (brand[e][d] != 0 && grid.isHolidayForEmployee(employeeId(e), days.get(d))) {
                count++;
            }
        }
        return count;
    }

    public static boolean isWeekend(LocalDate day) {
        return switch (day.getDayOfWeek()) {
            case SATURDAY, SUNDAY -> true;
            default -> false;
        };
    }

    /** True when this employee has an assignment for that brand-process active on that day. */
    public boolean canServe(int e, long brandProcessId, LocalDate day) {
        List<EngineInput.AssignmentDef> list = assignmentsByEmployee.get(employees.get(e).id());
        if (list == null) {
            return false;
        }
        for (EngineInput.AssignmentDef a : list) {
            if (a.brandProcessId() == brandProcessId && a.activeOn(day)) {
                return true;
            }
        }
        return false;
    }

    /** True when this employee has an open assigned process of that brand on that day. */
    public boolean canServeBrand(int e, long brandId, LocalDate day) {
        return grid.canServeBrand(employeeId(e), brandId, day);
    }

    public RosterState copy() {
        RosterState copy = new RosterState(input, grid);
        for (int e = 0; e < brand.length; e++) {
            System.arraycopy(brand[e], 0, copy.brand[e], 0, brand[e].length);
            System.arraycopy(weeklyOff[e], 0, copy.weeklyOff[e], 0, weeklyOff[e].length);
            System.arraycopy(blocked[e], 0, copy.blocked[e], 0, blocked[e].length);
            System.arraycopy(onLeave[e], 0, copy.onLeave[e], 0, onLeave[e].length);
        }
        return copy;
    }

    public void replaceWith(RosterState other) {
        for (int e = 0; e < brand.length; e++) {
            System.arraycopy(other.brand[e], 0, brand[e], 0, brand[e].length);
            System.arraycopy(other.weeklyOff[e], 0, weeklyOff[e], 0, weeklyOff[e].length);
        }
    }

    public List<RosterPlan.Cell> toCells() {
        List<RosterPlan.Cell> cells = new ArrayList<>(employees.size() * days.size());
        for (int e = 0; e < employees.size(); e++) {
            long employeeId = employees.get(e).id();
            for (int d = 0; d < days.size(); d++) {
                LocalDate day = days.get(d);
                Long brandProcessId = null;
                DayStatus status;
                if (brand[e][d] != 0) {
                    EngineInput.BrandProcessDef display
                            = grid.displayProcess(employeeId, brand[e][d], day);
                    if (display != null) {
                        brandProcessId = display.id();
                        status = DayStatus.WORKING;
                    } else {
                        status = idleStatus(e, d, day);
                    }
                } else {
                    status = idleStatus(e, d, day);
                }
                cells.add(new RosterPlan.Cell(employeeId, day, brandProcessId, status));
            }
        }
        return cells;
    }

    /** Explain an idle day in the order a person would: leave, block, holiday, rest, idle. */
    private DayStatus idleStatus(int e, int d, LocalDate day) {
        if (onLeave[e][d]) {
            return DayStatus.LEAVE;
        }
        if (blocked[e][d]) {
            return DayStatus.UNAVAILABLE;
        }
        long employeeId = employees.get(e).id();
        if (!grid.hasOpenAssignedProcess(employeeId, day) && grid.isHolidayForEmployee(employeeId, day)) {
            return DayStatus.PUBLIC_HOLIDAY;
        }
        if (weeklyOff[e][d]) {
            return DayStatus.WEEKLY_OFF;
        }
        return DayStatus.NOT_SCHEDULED;
    }
}
