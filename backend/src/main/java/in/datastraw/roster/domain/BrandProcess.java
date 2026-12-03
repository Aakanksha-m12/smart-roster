package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The unit of demand: one brand running one process.
 *
 * A brand can run several processes with different calendars and minimum headcounts
 * (Aurelia runs CS 365 days and NDR Monday-Saturday), so everything downstream -
 * assignments, coverage, conflicts - is keyed on this id, never on brand_id alone.
 */
@Entity
@Table(name = "brand_process")
public class BrandProcess {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "brand_id", nullable = false)
    private Long brandId;

    @Column(name = "process_id", nullable = false)
    private Long processId;

    @Column(name = "operating_calendar_id", nullable = false)
    private Long operatingCalendarId;

    @Column(name = "min_headcount", nullable = false)
    private Integer minHeadcount;

    @Column(nullable = false)
    private Integer priority;

    /** False when the brand does not buy this process; demand is not created for it. */
    @Column(nullable = false)
    private Boolean active;

    protected BrandProcess() {
    }

    public Long getId() {
        return id;
    }

    public Long getBrandId() {
        return brandId;
    }

    public Long getProcessId() {
        return processId;
    }

    public Long getOperatingCalendarId() {
        return operatingCalendarId;
    }

    public Integer getMinHeadcount() {
        return minHeadcount;
    }

    public Integer getPriority() {
        return priority;
    }

    public Boolean getActive() {
        return active;
    }
}
