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
 *   brandProcess[e][d] - the brand-process served that day, or 0 when none yet
 *   weeklyOff[e][d]    - the weekly rest day chosen by OffPlacer
 *   blocked[e][d]      - approved leave or an availability block
 *
 * "Off" and "not yet assigned" must never collapse into the same value: if they do,
 * the assigner happily fills a day that was just marked as somebody's weekly off.
 * Leave also does not count as a weekly off, so a roster cannot spend leave as rest.
 */
public final class RosterState {

    private final EngineInput input;
    private final List<EngineInput.EmployeeDef> employees;
    private final List<LocalDate> days;
    private final Map<Long, List<EngineInput.AssignmentDef>> assignmentsByEmployee;
    private final long[][] brandProcess;
    private final boolean[][] weeklyOff;
    private final boolean[][] blocked;
    private final boolean[][] onLeave;

    private RosterState(EngineInput input, List<LocalDate> days) {
        this.input = input;
        this.employees = List.copyOf(input.employees());
        this.days = List.copyOf(days);
        this.assignmentsByEmployee = new HashMap<>();
        for (EngineInput.AssignmentDef a : input.assignments()) {
            assignmentsByEmployee.computeIfAbsent(a.employeeId(), k -> new ArrayList<>()).add(a);
        }
        this.brandProcess = new long[employees.size()][days.size()];
        this.weeklyOff = new boolean[employees.size()][days.size()];
        this.blocked = new boolean[employees.size()][days.size()];
        this.onLeave = new boolean[employees.size()][days.size()];
    }

    public static RosterState create(EngineInput input, DemandGrid grid) {
        RosterState state = new RosterState(input, grid.days());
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

    public long brandProcessAt(int e, int d) {
        return brandProcess[e][d];
    }

    public void setBrandProcess(int e, int d, long brandProcessId) {
        brandProcess[e][d] = brandProcessId;
    }

    public boolean isBlocked(int e, int d) {
        return blocked[e][d];
    }

    public boolean isWeeklyOff(int e, int d) {
        return weeklyOff[e][d];
    }

    public void setWeeklyOff(int e, int d, boolean value) {
        weeklyOff[e][d] = value;
    }

    /** True when this employee-day can still take a brand: not blocked, not off, not taken. */
    public boolean isAvailable(int e, int d) {
        return !blocked[e][d] && !weeklyOff[e][d] && brandProcess[e][d] == 0;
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
        for (int i = d - 1; i >= 0 && brandProcess[e][i] != 0; i--) {
            run++;
        }
        return run;
    }

    public int weekendShifts(int e) {
        int count = 0;
        for (int d = 0; d < days.size(); d++) {
            if (brandProcess[e][d] != 0 && isWeekend(days.get(d))) {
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

    public RosterState copy() {
        RosterState copy = new RosterState(input, days);
        for (int e = 0; e < brandProcess.length; e++) {
            System.arraycopy(brandProcess[e], 0, copy.brandProcess[e], 0, brandProcess[e].length);
            System.arraycopy(weeklyOff[e], 0, copy.weeklyOff[e], 0, weeklyOff[e].length);
            System.arraycopy(blocked[e], 0, copy.blocked[e], 0, blocked[e].length);
            System.arraycopy(onLeave[e], 0, copy.onLeave[e], 0, onLeave[e].length);
        }
        return copy;
    }

    public void replaceWith(RosterState other) {
        for (int e = 0; e < brandProcess.length; e++) {
            System.arraycopy(other.brandProcess[e], 0, brandProcess[e], 0, brandProcess[e].length);
            System.arraycopy(other.weeklyOff[e], 0, weeklyOff[e], 0, weeklyOff[e].length);
        }
    }

    public List<RosterPlan.Cell> toCells() {
        List<RosterPlan.Cell> cells = new ArrayList<>(employees.size() * days.size());
        for (int e = 0; e < employees.size(); e++) {
            for (int d = 0; d < days.size(); d++) {
                boolean working = brandProcess[e][d] != 0;
                DayStatus status = working ? DayStatus.WORKING
                        : onLeave[e][d] ? DayStatus.LEAVE
                        : blocked[e][d] ? DayStatus.UNAVAILABLE
                        : DayStatus.WEEKLY_OFF;
                cells.add(new RosterPlan.Cell(
                        employees.get(e).id(),
                        days.get(d),
                        working ? Long.valueOf(brandProcess[e][d]) : null,
                        status));
            }
        }
        return cells;
    }
}
