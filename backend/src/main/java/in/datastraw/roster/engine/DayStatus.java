package in.datastraw.roster.engine;

/**
 * Why an employee is or is not working on a given day.
 *
 * Mirrors the roster_day.status enum in the schema. A non-working day must always be
 * explainable: an unexplained absence is exactly the kind of thing that makes a roster
 * impossible to defend in a review.
 */
public enum DayStatus {

    /** The employee serves the brand-process in the same cell. */
    WORKING,

    /** The employee's weekly rest day, chosen by OffPlacer. */
    WEEKLY_OFF,

    /** A public holiday that closes every process the employee is assigned to. */
    PUBLIC_HOLIDAY,

    /** Approved leave. */
    LEAVE,

    /** Time off earned by working a public holiday. */
    COMP_OFF,

    /** An availability block: training, travel, anything not leave. */
    UNAVAILABLE,

    /**
     * Nothing to do: the client's calendars are closed that day (a Sunday for a Mon-Fri
     * brand, say). This is deliberately NOT a weekly off - counting it as one is what
     * made the old roster report the wrong number of rest days for Mon-Sat staff.
     */
    NOT_SCHEDULED
}
