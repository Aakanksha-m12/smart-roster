package in.datastraw.roster.engine;

/**
 * Per-day limits on the share of people who may be off at the same time.
 *
 * These are soft caps: the placer treats an over-cap day as expensive, and the
 * validator reports it when a rule such as "sole owner of a 365-day process" makes it
 * unavoidable. Exceeding a cap is never silent.
 */
public record OffCaps(double companyShare, double podShare) {

    public static OffCaps defaults() {
        return new OffCaps(0.30, 0.35);
    }

    public OffCaps {
        if (companyShare <= 0 || companyShare > 1 || podShare <= 0 || podShare > 1) {
            throw new IllegalArgumentException("off cap shares must be in (0, 1]");
        }
    }

    public int companyLimit(int employees) {
        return Math.max(1, (int) Math.floor(employees * companyShare));
    }

    public int podLimit(int podEmployees) {
        return Math.max(1, (int) Math.floor(podEmployees * podShare));
    }
}
