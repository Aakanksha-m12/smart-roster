package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * One employee on one day.
 *
 * The database check constraint ck_rd_brand is the same invariant the engine's
 * RosterPlan.Cell enforces in memory: brand_id is present exactly when status is
 * WORKING. Keeping both makes a corrupt row impossible to write from either side.
 */
@Entity
@Table(name = "roster_day")
public class RosterDay {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "roster_id", nullable = false)
    private Long rosterId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(nullable = false)
    private LocalDate day;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "brand_id")
    private Long brandId;

    @Column(name = "brand_process_id")
    private Long brandProcessId;

    @Column(name = "is_manual", nullable = false)
    private Boolean manual;

    @Column(length = 255)
    private String note;

    @Column(name = "is_relief", nullable = false)
    private Boolean relief;

    @Column(name = "relief_reason", length = 255)
    private String reliefReason;

    @Column(name = "is_locked", nullable = false)
    private Boolean locked;

    @Column(name = "locked_by")
    private Long lockedBy;

    @Column(name = "locked_at")
    private java.time.LocalDateTime lockedAt;

    @Column(name = "lock_reason", length = 255)
    private String lockReason;

    protected RosterDay() {
    }

    public RosterDay(Long rosterId, Long employeeId, LocalDate day, String status,
            Long brandId, Long brandProcessId, String note) {
        this.rosterId = rosterId;
        this.employeeId = employeeId;
        this.day = day;
        this.status = status;
        this.brandId = brandId;
        this.brandProcessId = brandProcessId;
        this.manual = false;
        this.note = note;
        this.relief = false;
        this.locked = false;
    }

    public Long getId() {
        return id;
    }

    public Long getRosterId() {
        return rosterId;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public LocalDate getDay() {
        return day;
    }

    public String getStatus() {
        return status;
    }

    public Long getBrandId() {
        return brandId;
    }

    public Long getBrandProcessId() {
        return brandProcessId;
    }

    public Boolean getManual() {
        return manual;
    }

    public String getNote() {
        return note;
    }

    public Boolean getRelief() {
        return relief;
    }

    public String getReliefReason() {
        return reliefReason;
    }

    public Boolean getLocked() {
        return locked;
    }

    public Long getLockedBy() {
        return lockedBy;
    }

    public java.time.LocalDateTime getLockedAt() {
        return lockedAt;
    }

    public String getLockReason() {
        return lockReason;
    }
}
