package in.datastraw.roster.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public final class AvailabilityDtos {

    private AvailabilityDtos() {
    }

    public record AvailabilityRow(
            Long id,
            Long employeeId,
            String employeeName,
            Long podId,
            String podName,
            LocalDate fromDate,
            LocalDate toDate,
            String kind,
            String note,
            int days) {
    }

    public record AvailabilityRequest(
            Long employeeId,
            @NotNull LocalDate fromDate,
            @NotNull LocalDate toDate,
            @NotBlank @Size(max = 20) String kind,
            @Size(max = 255) String note) {
    }

    public record AvailabilityResult(
            AvailabilityRow block,
            boolean regenerationRecommended) {
    }

    /**
     * What a proposed block would remove, computed before saving. It mirrors the leave
     * preview: rostered working days, the processes affected and how many of those days
     * are already at or below required coverage.
     */
    public record AvailabilityPreview(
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
}
