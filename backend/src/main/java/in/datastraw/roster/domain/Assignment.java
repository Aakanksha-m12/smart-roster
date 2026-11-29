package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * The share of an employee's capacity promised to one brand-process.
 *
 * allocation_pct is a percentage, not a headcount: Manish holds 100% on one process
 * and 20% on another, which is the seeded 120% over-allocation the feasibility report
 * has to surface rather than silently normalise.
 */
@Entity
@Table(name = "assignment")
public class Assignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "brand_process_id", nullable = false)
    private Long brandProcessId;

    @Column(name = "allocation_pct", nullable = false)
    private Integer allocationPct;

    @Column(name = "is_primary", nullable = false)
    private Boolean primary;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    protected Assignment() {
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public Long getBrandProcessId() {
        return brandProcessId;
    }

    public Integer getAllocationPct() {
        return allocationPct;
    }

    public Boolean getPrimary() {
        return primary;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    /** True when the assignment overlaps [from, to] at all. */
    public boolean overlaps(LocalDate from, LocalDate to) {
        return !effectiveFrom.isAfter(to) && (effectiveTo == null || !effectiveTo.isBefore(from));
    }

    /** True on a specific day. Used when the engine asks "can this person serve this process today?". */
    public boolean activeOn(LocalDate day) {
        return !day.isBefore(effectiveFrom) && (effectiveTo == null || !day.isAfter(effectiveTo));
    }
}
