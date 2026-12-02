package in.datastraw.roster.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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

    public record LeaveCreateRequest(
            Long employeeId,
            @NotBlank @Size(max = 20) String leaveType,
            @NotNull LocalDate fromDate,
            @NotNull LocalDate toDate,
            @Size(max = 255) String reason) {
    }

    /**
     * What approving this request would change, computed before anything is saved.
     *
     * The preview is deliberately honest about an existing roster: it counts the
     * employee's rostered working days in the range and how many of them are already at
     * or below the required headcount, because those are the slots that would become
     * gaps.
     */
    public record LeavePreview(
            Long employeeId,
            LocalDate fromDate,
            LocalDate toDate,
            int calendarDays,
            int weekdays,
            List<String> months,
            int scheduledWorkingDays,
            int coverageAtRisk,
            List<String> affectedBrandProcesses,
            boolean rosterExists,
            boolean publishedOverlap,
            boolean regenerationRecommended,
            List<String> warnings) {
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
