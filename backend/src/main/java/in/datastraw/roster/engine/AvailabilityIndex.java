package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One place that answers "is this person unavailable on this day, and why?".
 *
 * The engine, validator, suggestion service, swap preview and repair all ask this
 * index instead of scanning the leave and block lists with nested streams. Approved
 * leave and availability blocks are both blockers; they differ only in the status the
 * roster shows. Availed comp-off days arrive as blocks from the assembler, which is how
 * a regenerated roster stops scheduling somebody who already took the day.
 */
public final class AvailabilityIndex {

    public enum Reason { AVAILABLE, LEAVE, UNAVAILABLE }

    private final Map<Long, Integer> indexByEmployee = new HashMap<>();
    private final Reason[][] reason;

    public AvailabilityIndex(EngineInput input, List<LocalDate> days) {
        this.reason = new Reason[input.employees().size()][days.size()];
        for (int e = 0; e < input.employees().size(); e++) {
            indexByEmployee.put(input.employees().get(e).id(), e);
            for (int d = 0; d < days.size(); d++) {
                reason[e][d] = Reason.AVAILABLE;
            }
        }
        for (EngineInput.LeaveDef leave : input.leaves()) {
            mark(leave.employeeId(), leave.from(), leave.to(), days, Reason.LEAVE);
        }
        for (EngineInput.BlockDef block : input.blocks()) {
            mark(block.employeeId(), block.from(), block.to(), days, Reason.UNAVAILABLE);
        }
    }

    private void mark(long employeeId, LocalDate from, LocalDate to, List<LocalDate> days,
            Reason value) {
        Integer e = indexByEmployee.get(employeeId);
        if (e == null) {
            return;
        }
        for (int d = 0; d < days.size(); d++) {
            LocalDate day = days.get(d);
            if (!day.isBefore(from) && !day.isAfter(to) && reason[e][d] != Reason.LEAVE) {
                reason[e][d] = value;
            }
        }
    }

    public Reason reason(long employeeId, LocalDate day, List<LocalDate> days) {
        Integer e = indexByEmployee.get(employeeId);
        if (e == null) {
            return Reason.AVAILABLE;
        }
        int d = days.indexOf(day);
        return d < 0 ? Reason.AVAILABLE : reason[e][d];
    }

    public boolean isBlocked(long employeeId, LocalDate day, List<LocalDate> days) {
        return reason(employeeId, day, days) != Reason.AVAILABLE;
    }

    public boolean isOnLeave(long employeeId, LocalDate day, List<LocalDate> days) {
        return reason(employeeId, day, days) == Reason.LEAVE;
    }
}
