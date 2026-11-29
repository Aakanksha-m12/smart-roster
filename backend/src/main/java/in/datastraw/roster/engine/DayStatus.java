package in.datastraw.roster.engine;

/**
 * Why an employee is or is not working on a given day.
 *
 * Mirrors the roster_day.status enum in the schema, minus PUBLIC_HOLIDAY and COMP_OFF,
 * which are applied when a plan is persisted rather than decided by the scheduler.
 * A non-working day must always be explainable: an unexplained absence is exactly the
 * kind of thing that makes a roster impossible to defend in a review.
 */
public enum DayStatus {

    /** The employee serves the brand-process in the same cell. */
    WORKING,

    /** The employee's weekly rest day. */
    WEEKLY_OFF,

    /** Approved leave. */
    LEAVE,

    /** An availability block: training, travel, anything not leave. */
    UNAVAILABLE
}
