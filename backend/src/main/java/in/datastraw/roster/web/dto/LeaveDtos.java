package in.datastraw.roster.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class LeaveDtos {

    private LeaveDtos() {
    }

    public record LeaveRow(
            Long id,
            Long employeeId,
            String employeeName,
            Long podId,
            String podName,
            String leaveType,
            LocalDate fromDate,
            LocalDate toDate,
            String reason,
            String status,
            LocalDateTime requestedAt,
            LocalDateTime decidedAt,
            String decisionNote,
            Boolean overrideBlocker) {
    }

    public record LeaveDecisionRequest(
            @NotBlank @Size(max = 20) String status,
            @Size(max = 255) String note) {
    }

    public record LeaveDecisionResult(
            LeaveRow leave,
            boolean regenerationRecommended) {
    }

    public record EmployeeLeaveImpact(
            Long employeeId,
            String employeeName,
            Long podId,
            String podName,
            int approvedDays,
            int pendingDays,
            List<LeaveRow> requests) {
    }

    public record LeaveImpact(
            String month,
            int approvedPersonDays,
            int pendingPersonDays,
            List<EmployeeLeaveImpact> employees) {
    }
}
