package in.datastraw.roster.validation;

/**
 * Every way a roster can be wrong, each with its default severity so the rule lives
 * in one place instead of being repeated at every call site.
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

    /** More than six consecutive working days. */
    CONSECUTIVE_DAYS(Severity.HIGH),

    /** The employee did not get the number of weekly offs their rule requires. */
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
