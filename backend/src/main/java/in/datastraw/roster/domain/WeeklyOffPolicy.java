package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One row per employee, keyed by employee_id.
 *
 * preferred_days is a comma-separated list such as "SUN" or "WED,THU". It is parsed in
 * the assembler, because the engine wants a Set&lt;DayOfWeek&gt; and the database wants a
 * short readable string.
 */
@Entity
@Table(name = "weekly_off_policy")
public class WeeklyOffPolicy {

    @Id
    @Column(name = "employee_id")
    private Long employeeId;

    @Column(nullable = false, length = 20)
    private String rule;

    @Column(name = "offs_per_week", nullable = false)
    private Integer offsPerWeek;

    @Column(name = "preferred_days", nullable = false, length = 20)
    private String preferredDays;

    @Column(nullable = false)
    private Boolean flexible;

    @Column(nullable = false, length = 16)
    private String policy;

    protected WeeklyOffPolicy() {
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getRule() {
        return rule;
    }

    public Integer getOffsPerWeek() {
        return offsPerWeek;
    }

    public String getPreferredDays() {
        return preferredDays;
    }

    public Boolean getFlexible() {
        return flexible;
    }

    /**
     * FIXED / PREFERRED / FLEXIBLE. Falls back to the legacy flag when an old row has
     * not been backfilled, so the engine never silently loses a preference.
     */
    public String getPolicy() {
        if (policy != null) {
            return policy;
        }
        return Boolean.TRUE.equals(flexible) ? "FLEXIBLE" : "PREFERRED";
    }
}
