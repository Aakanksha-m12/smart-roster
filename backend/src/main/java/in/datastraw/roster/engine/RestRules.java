package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.time.temporal.WeekFields;

/**
 * The single implementation of the rest rule.
 *
 * Six consecutive working days is the hard maximum. Every non-working day breaks a
 * run, but only a weekly off or a regular calendar-closed weekday credits the weekly
 * rest entitlement: a public holiday and leave are a break, not a rest credit.
 *
 * The engine, validator, suggestion service, swap preview and repair all call these
 * methods instead of re-implementing a loop with a literal 6 in it.
 */
public final class RestRules {

    public static final int MAX_CONSECUTIVE_DAYS = 6;

    private RestRules() {
    }

    /** Longest run of working days, including a run carried in from the previous month. */
    public static int longestRun(int carry, boolean[] working) {
        int run = clampCarry(carry);
        int longest = run;
        for (boolean works : working) {
            if (works) {
                run++;
                longest = Math.max(longest, run);
            } else {
                run = 0;
            }
        }
        return longest;
    }

    /** Consecutive working days immediately before index d. */
    public static int streakBefore(int carry, boolean[] working, int d) {
        int run = 0;
        for (int i = d - 1; i >= 0 && working[i]; i--) {
            run++;
        }
        return run == d ? run + clampCarry(carry) : run;
    }

    /** True when making index d a working day would create a seventh consecutive day. */
    public static boolean wouldExceed(int carry, boolean[] working, int d) {
        return streakBefore(carry, working, d) >= MAX_CONSECUTIVE_DAYS;
    }

    /**
     * Exact minimum offs needed to keep every run at six days or less.
     *
     * A schedulable day is a day the employee could work (an assigned process is open
     * and they are not on leave). A non-schedulable day breaks the stretch and, because
     * it is either a closed weekday or leave, never needs an off of its own. The first
     * stretch is seeded with the carried run; subsequent stretches start from zero.
     */
    public static int restMinimum(int carry, boolean[] schedulable) {
        int offs = 0;
        int run = clampCarry(carry);
        for (boolean day : schedulable) {
            if (day) {
                run++;
                if (run > MAX_CONSECUTIVE_DAYS) {
                    offs++;
                    run = 0;
                }
            } else {
                run = 0;
            }
        }
        return offs;
    }

    /** The ISO week key used by the one-off-per-ISO-week rule, e.g. "2026-49". */
    public static String isoWeekKey(LocalDate day) {
        int year = day.get(WeekFields.ISO.weekBasedYear());
        int week = day.get(WeekFields.ISO.weekOfWeekBasedYear());
        return year + "-" + week;
    }

    public static int isoWeek(LocalDate day) {
        return day.get(WeekFields.ISO.weekOfWeekBasedYear());
    }

    public static int isoWeekYear(LocalDate day) {
        return day.get(WeekFields.ISO.weekBasedYear());
    }

    private static int clampCarry(int carry) {
        return Math.max(0, Math.min(MAX_CONSECUTIVE_DAYS, carry));
    }
}
