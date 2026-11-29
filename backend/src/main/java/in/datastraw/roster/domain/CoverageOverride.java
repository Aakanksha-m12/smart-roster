package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * A one-day change to a brand-process's required headcount.
 *
 * The seeded example is Nordic CS needing 3 people on 2026-03-16 for a campaign
 * launch. Overrides win over min_headcount but never over a closed calendar day.
 */
@Entity
@Table(name = "coverage_override")
public class CoverageOverride {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "brand_process_id", nullable = false)
    private Long brandProcessId;

    @Column(nullable = false)
    private LocalDate day;

    @Column(name = "required_headcount", nullable = false)
    private Integer requiredHeadcount;

    @Column(length = 255)
    private String reason;

    protected CoverageOverride() {
    }

    public Long getId() {
        return id;
    }

    public Long getBrandProcessId() {
        return brandProcessId;
    }

    public LocalDate getDay() {
        return day;
    }

    public Integer getRequiredHeadcount() {
        return requiredHeadcount;
    }

    public String getReason() {
        return reason;
    }
}
