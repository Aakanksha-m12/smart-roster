package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mutable working copy of one month.
 *
 * Four independent facts per employee-day, which is why they are separate arrays:
 *
 *   brand[e][d]     - the BRAND served that day, or 0 when none yet
 *   weeklyOff[e][d] - the rest day chosen by OffPlacer
 *   relief[e][d]    - a temporary assignment that does not change master data
 *   blocked[e][d]   - approved leave, an availability block or an availed comp-off
 *
 * A person works a brand, not a process. Working brand B credits every open process of
 * B the employee is assigned to, which is the whole reason a small team can cover a
 * multi-process brand. The display process is resolved only when the plan is written.
 *
 * "Off" and "not yet assigned" must never collapse into the same value. A regular
 * calendar-closed weekday is CLOSED and credits weekly rest; a public holiday is
 * PUBLIC_HOLIDAY and does not; neither is a WEEKLY_OFF.
 */
public final class RosterState {

    private final EngineInput input;
    private final DemandGrid grid;
    private final List<EngineInput.EmployeeDef> employees;
    private final List<LocalDate> days;
    private final AvailabilityIndex availability;
    private final AssignmentIndex assignments;
    private final long[][] brand;
    private final boolean[][] weeklyOff;
    private final boolean[][] blocked;
    private final boolean[][] onLeave;
    private final boolean[][] relief;
    private final int[] carry;

    private RosterState(EngineInput input, DemandGrid grid) {
        this.input = input;
        this.grid = grid;
        this.employees = List.copyOf(input.employees());
        this.days = List.copyOf(grid.days());
        this.availability = new AvailabilityIndex(input, days);
        this.assignments = new AssignmentIndex(input);
        this.brand = new long[employees.size()][days.size()];
        this.weeklyOff = new boolean[employees.size()][days.size()];
        this.blocked = new boolean[employees.size()][days.size()];
        this.onLeave = new boolean[employees.size()][days.size()];
        this.relief = new boolean[employees.size()][days.size()];
        this.carry = new int[employees.size()];
        for (int e = 0; e < employees.size(); e++) {
            carry[e] = input.carryFor(employees.get(e).id());
        }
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
                AvailabilityIndex.Reason reason = availability.reason(employeeId, day, days);
                blocked[e][d] = reason != AvailabilityIndex.Reason.AVAILABLE;
                onLeave[e][d] = reason == AvailabilityIndex.Reason.LEAVE;
            }
        }
    }

    public DemandGrid grid() {
        return grid;
    }

    public EngineInput input() {
        return input;
    }

    public AvailabilityIndex availability() {
        return availability;
    }

    public AssignmentIndex assignments() {
        return assignments;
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
        if (brand[e][d] != brandId) {
            // A move to another brand invalidates any relief marker from the old cell.
            relief[e][d] = false;
        }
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

    public boolean isRelief(int e, int d) {
        return relief[e][d];
    }

    public void setRelief(int e, int d, boolean value) {
        relief[e][d] = value;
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

    /** Consecutive working days immediately before day d, including a carried run. */
    public int streakBefore(int e, int d) {
        return RestRules.streakBefore(carry[e], workingRow(e), d);
    }

    /** Consecutive working days immediately after day d. */
    public int streakAfter(int e, int d) {
        int run = 0;
        for (int i = d + 1; i < days.size() && brand[e][i] != 0; i++) {
            run++;
        }
        return run;
    }

    /**
     * True when giving this employee a brand on day d would create a run longer than the
     * rest limit. Both sides matter: relief runs after the base assignment exists, so a
     * day between two already-working stretches can bridge them into a seventh.
     */
    public boolean wouldExceedRun(int e, int d) {
        return streakBefore(e, d) + 1 + streakAfter(e, d) > RestRules.MAX_CONSECUTIVE_DAYS;
    }

    /** Longest run of consecutive working days for this employee, carry included. */
    public int longestRun(int e) {
        return RestRules.longestRun(carry[e], workingRow(e));
    }

    private boolean[] workingRow(int e) {
        boolean[] working = new boolean[days.size()];
        for (int d = 0; d < days.size(); d++) {
            working[d] = brand[e][d] != 0;
        }
        return working;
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
            long brandId = brand[e][d];
            if (brandId != 0 && grid.holidayAppliesToBrand(brandId, days.get(d))) {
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
        return assignments.assignedTo(employeeId(e), brandProcessId, day);
    }

    /** True when this employee has an open assigned process of that brand on that day. */
    public boolean canServeBrand(int e, long brandId, LocalDate day) {
        return grid.canServeBrand(employeeId(e), brandId, day);
    }

    /** True when relief would be qualified (assigned or trained) for an open process. */
    public boolean canServeBrandThroughEligibility(int e, long brandId, LocalDate day) {
        return assignments.canServeBrand(employeeId(e), brandId, day, grid);
    }

    /** A regular calendar-closed weekday for this employee (credits weekly rest). */
    public boolean isClosedDay(int e, int d) {
        long employeeId = employeeId(e);
        LocalDate day = days.get(d);
        return assignments.hasAnyAssignment(employeeId)
                && !blocked[e][d]
                && !grid.hasOpenAssignedProcess(employeeId, day)
                && !grid.isHolidayForEmployee(employeeId, day);
    }

    /** A public holiday that closed every process this employee could have worked. */
    public boolean isHolidayDay(int e, int d) {
        long employeeId = employeeId(e);
        return !blocked[e][d]
                && !grid.hasOpenAssignedProcess(employeeId, days.get(d))
                && grid.isHolidayForEmployee(employeeId, days.get(d));
    }

    public RosterState copy() {
        RosterState copy = new RosterState(input, grid);
        for (int e = 0; e < brand.length; e++) {
            System.arraycopy(brand[e], 0, copy.brand[e], 0, brand[e].length);
            System.arraycopy(weeklyOff[e], 0, copy.weeklyOff[e], 0, weeklyOff[e].length);
            System.arraycopy(blocked[e], 0, copy.blocked[e], 0, blocked[e].length);
            System.arraycopy(onLeave[e], 0, copy.onLeave[e], 0, onLeave[e].length);
            System.arraycopy(relief[e], 0, copy.relief[e], 0, relief[e].length);
        }
        return copy;
    }

    public void replaceWith(RosterState other) {
        for (int e = 0; e < brand.length; e++) {
            System.arraycopy(other.brand[e], 0, brand[e], 0, brand[e].length);
            System.arraycopy(other.weeklyOff[e], 0, weeklyOff[e], 0, weeklyOff[e].length);
            System.arraycopy(other.relief[e], 0, relief[e], 0, relief[e].length);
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
                    EngineInput.BrandProcessDef display = relief[e][d]
                            ? reliefProcess(employeeId, brand[e][d], day)
                            : grid.displayProcess(employeeId, brand[e][d], day);
                    if (display != null) {
                        brandProcessId = display.id();
                        status = DayStatus.WORKING;
                    } else {
                        status = idleStatus(e, d, day);
                    }
                } else {
                    status = idleStatus(e, d, day);
                }
                cells.add(new RosterPlan.Cell(employeeId, day, brandProcessId, status,
                        relief[e][d] && status == DayStatus.WORKING));
            }
        }
        return cells;
    }

    /** The process to display for relief cover: the best open process they qualify for. */
    private EngineInput.BrandProcessDef reliefProcess(long employeeId, long brandId, LocalDate day) {
        EngineInput.BrandProcessDef best = null;
        for (long bpId : assignments.openCoverableProcesses(employeeId, brandId, day, grid)) {
            EngineInput.BrandProcessDef bp = assignments.process(bpId);
            if (bp == null) {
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

    /** Explain an idle day in the order a person would: leave, block, holiday, closed, rest, idle. */
    private DayStatus idleStatus(int e, int d, LocalDate day) {
        if (onLeave[e][d]) {
            return DayStatus.LEAVE;
        }
        if (blocked[e][d]) {
            return DayStatus.UNAVAILABLE;
        }
        if (isHolidayDay(e, d)) {
            return DayStatus.PUBLIC_HOLIDAY;
        }
        if (isClosedDay(e, d)) {
            return DayStatus.CLOSED;
        }
        if (weeklyOff[e][d]) {
            return DayStatus.WEEKLY_OFF;
        }
        return DayStatus.IDLE_AVAILABLE;
    }
}
