package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * Leave requested by an employee.
 *
 * Only APPROVED leave is allowed to reduce capacity. PENDING must never block a day:
 * the seeded Ishita Roy request for 20-21 March 2026 is deliberately PENDING, and a
 * roster that treats it as approved would quietly lose two days of cover.
 */
@Entity
@Table(name = "leave_request")
public class LeaveRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "leave_type", nullable = false, length = 20)
    private String leaveType;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "to_date", nullable = false)
    private LocalDate toDate;

    @Column(length = 255)
    private String reason;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "override_blocker", nullable = false)
    private Boolean overrideBlocker;

    @Column(name = "requested_at", insertable = false, updatable = false)
    private java.time.LocalDateTime requestedAt;

    @Column(name = "decided_by", insertable = false, updatable = false)
    private Long decidedBy;

    @Column(name = "decided_at", insertable = false, updatable = false)
    private java.time.LocalDateTime decidedAt;

    @Column(name = "decision_note", insertable = false, updatable = false)
    private String decisionNote;

    protected LeaveRequest() {
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getLeaveType() {
        return leaveType;
    }

    public LocalDate getFromDate() {
        return fromDate;
    }

    public LocalDate getToDate() {
        return toDate;
    }

    public String getReason() {
        return reason;
    }

    public String getStatus() {
        return status;
    }

    public Boolean getOverrideBlocker() {
        return overrideBlocker;
    }

    public java.time.LocalDateTime getRequestedAt() {
        return requestedAt;
    }

    public Long getDecidedBy() {
        return decidedBy;
    }

    public java.time.LocalDateTime getDecidedAt() {
        return decidedAt;
    }

    public String getDecisionNote() {
        return decisionNote;
    }

    public boolean isApproved() {
        return "APPROVED".equals(status);
    }

    public boolean covers(LocalDate day) {
        return !day.isBefore(fromDate) && !day.isAfter(toDate);
    }
}
