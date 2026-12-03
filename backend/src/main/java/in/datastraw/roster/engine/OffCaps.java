package in.datastraw.roster.engine;

import java.time.DayOfWeek;

/**
 * Per-day limits on the share of people who may be off at the same time.
 *
 * Weekends are separate on purpose: Saturday and Sunday usually carry the highest
 * customer volume, so a 30% company-wide off share is unsafe there. The weekend share
 * defaults lower (20%) and can be tuned in application.yml under
 * {@code roster.off-caps.weekend-share}.
 *
 * The caps are soft during generation: the placer treats an over-cap day as expensive,
 * and the validator reports an exceeded cap instead of hiding it. When a hard rule
 * (a FIXED weekly off, a sole owner of a 365-day process) makes the cap impossible,
 * that conflict is visible before publish rather than silently accepted.
 */
public record OffCaps(double companyShare, double podShare, double weekendShare) {

    public static OffCaps defaults() {
        return new OffCaps(0.30, 0.35, 0.20);
    }

    /** Backwards-compatible constructor: weekday share also applies to the weekend. */
    public OffCaps(double companyShare, double podShare) {
        this(companyShare, podShare, companyShare);
    }

    public OffCaps {
        requireShare(companyShare, "companyShare");
        requireShare(podShare, "podShare");
        requireShare(weekendShare, "weekendShare");
    }

    private static void requireShare(double share, String name) {
        if (share <= 0 || share > 1) {
            throw new IllegalArgumentException(name + " must be in (0, 1]");
        }
    }

    public int companyLimit(int employees) {
        return limit(employees, companyShare);
    }

    public int podLimit(int podEmployees) {
        return limit(podEmployees, podShare);
    }

    /** Company cap for a specific day: lower on Saturday and Sunday. */
    public int companyLimit(int employees, DayOfWeek day) {
        return limit(employees, shareFor(day));
    }

    /** Pod cap for a specific day: lower on Saturday and Sunday. */
    public int podLimit(int podEmployees, DayOfWeek day) {
        return limit(podEmployees, shareFor(day));
    }

    private double shareFor(DayOfWeek day) {
        return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY
                ? weekendShare : companyShare;
    }

    private static int limit(int people, double share) {
        return Math.max(1, (int) Math.floor(people * share));
    }
}
