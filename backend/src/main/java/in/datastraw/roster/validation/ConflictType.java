package in.datastraw.roster.validation;

/**
 * Every way a roster can be wrong, each with its default severity so the rule lives
 * in one place instead of being repeated at every call site.
 *
 * Mandatory rules are BLOCKER: a roster that breaks rest, leave, closed days, ISO-week
 * rest, missing cells or assignment is not publishable. Coverage gaps stay blockers in
 * the report but can be acknowledged with a written reason at publish time.
 */
public enum ConflictType {

    /** A required slot has nobody on it. */
    UNCOVERED_SLOT(Severity.BLOCKER),

    /** Somebody is on the process, but below its minimum headcount. */
    UNDER_MIN_HEADCOUNT(Severity.BLOCKER),

    /** Somebody is rostered on a day of approved leave or an availability block. */
    LEAVE_CLASH(Severity.BLOCKER),

    /** The same employee appears twice on the same day. */
    DOUBLE_BOOKED(Severity.BLOCKER),

    /** The employee has no assignment for the brand-process they were put on. */
    UNAUTHORISED_BRAND_PROCESS(Severity.BLOCKER),

    /** An employee-day row is missing entirely. */
    MISSING_CELL(Severity.BLOCKER),

    /** Somebody is rostered on a closed calendar day or a public holiday. */
    WORKING_ON_CLOSED_DAY(Severity.BLOCKER),

    /** More than six consecutive working days. */
    CONSECUTIVE_DAYS(Severity.BLOCKER),

    /** An ISO week has fewer rest credits than the employee's rule requires. */
    ISO_WEEK_OFF_MISSING(Severity.BLOCKER),

    /** A weekly off or comp-off has no supporting credit (or a closed-day off). */
    COMP_OFF_WITHOUT_CREDIT(Severity.BLOCKER),

    /** The persisted status is not one the engine understands. */
    CORRUPT_DAY_STATUS(Severity.BLOCKER),

    /** A roster_day row references an employee who is not in master data. */
    UNKNOWN_EMPLOYEE(Severity.BLOCKER),

    /** Too many people are off on one day (soft cap, reported not silently accepted). */
    OFF_CAP_EXCEEDED(Severity.MEDIUM),

    /** A person is counted on one brand while another brand needs the same skill. */
    RESOURCE_CONTENTION(Severity.HIGH),

    /**
     * Retained for historical reports only. The rule is now reported as
     * ISO_WEEK_OFF_MISSING or CONSECUTIVE_DAYS, which name the exact week or run.
     */
    OFF_COUNT_MISMATCH(Severity.MEDIUM),

    /** A weekly off landed on a day the employee did not prefer. */
    OFF_PREFERENCE_MISS(Severity.LOW);

    private final Severity severity;

    ConflictType(Severity severity) {
        this.severity = severity;
    }

    public Severity severity() {
        return severity;
    }
}
