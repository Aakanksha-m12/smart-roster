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

    /** The employee's weekly rest day, chosen by OffPlacer. Credits weekly rest. */
    WEEKLY_OFF,

    /** A public holiday that closes every process the employee is assigned to. Breaks a run, does not credit rest. */
    PUBLIC_HOLIDAY,

    /** Approved leave. Breaks a run, does not credit rest. */
    LEAVE,

    /** Time off earned by working a public holiday. */
    COMP_OFF,

    /** An availability block: training, travel, anything not leave. */
    UNAVAILABLE,

    /**
     * A regular calendar-closed weekday (a Sunday for a Mon-Fri brand). It breaks a
     * working run and, unlike a public holiday, credits the weekly rest entitlement.
     */
    CLOSED,

    /**
     * Capacity, not absence: the client is open, the person could work, but no slot
     * needed them. Kept separate from CLOSED so the UI never says "client closed".
     */
    IDLE_AVAILABLE,

    /**
     * A status value that is not part of the enum. The conflict service maps it here so
     * corrupt data is reported instead of being disguised as a weekly off.
     */
    CORRUPT,

    /**
     * Legacy name for a closed calendar day. Never emitted by the new engine; kept so
     * persisted historical rosters and old tests still decode.
     *
     * @deprecated use {@link #CLOSED} or {@link #IDLE_AVAILABLE}
     */
    @Deprecated
    NOT_SCHEDULED
}
