package in.datastraw.roster.validation;

import java.time.LocalDate;

/**
 * One detected problem, with everything the UI needs to explain and fix it.
 *
 * count is 1 for a point problem and the size of the deficit for a coverage problem,
 * so summing counts gives the number of missing person-days rather than the number of
 * rows, which is what a manager actually cares about.
 */
public record Conflict(
        ConflictType type,
        Severity severity,
        LocalDate day,
        Long employeeId,
        Long brandProcessId,
        int count,
        String message,
        String suggestion) {

    public static Conflict of(ConflictType type, LocalDate day, Long employeeId, Long brandProcessId,
            int count, String message, String suggestion) {
        return new Conflict(type, type.severity(), day, employeeId, brandProcessId, count, message, suggestion);
    }

    public boolean isBlocker() {
        return severity.isBlocker();
    }
}
