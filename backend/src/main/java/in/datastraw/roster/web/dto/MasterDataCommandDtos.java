package in.datastraw.roster.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Write shapes for master data.
 *
 * These are deliberately separate from the read rows. A request only names the fields
 * a manager may set; ids, timestamps and derived columns are never accepted from the
 * client, so a crafted body cannot mass-assign them.
 */
public final class MasterDataCommandDtos {

    private MasterDataCommandDtos() {
    }

    public record PodRequest(
            @NotBlank @Size(max = 60) String name,
            @Size(max = 255) String description,
            Long leadEmployeeId) {
    }

    public record BrandRequest(
            @NotBlank @Size(max = 12) String code,
            @NotBlank @Size(max = 120) String name,
            Long owningPodId,
            @Size(max = 40) String timezone,
            @Size(max = 20) String status) {
    }

    public record ProcessRequest(
            @NotBlank @Size(max = 16) String code,
            @NotBlank @Size(max = 60) String name,
            @Size(max = 255) String description) {
    }

    public record EmployeeRequest(
            @NotBlank @Size(max = 16) String code,
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Size(max = 160) String email,
            @NotNull Long podId,
            @Size(max = 60) String roleTitle,
            @Size(max = 20) String employmentType,
            @Size(max = 20) String status,
            LocalDate joinedOn) {
    }

    public record AssignmentRequest(
            @NotNull Long employeeId,
            @NotNull Long brandProcessId,
            @NotNull @Min(1) @Max(100) Integer allocationPct,
            Boolean primary,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo) {
    }

    public record HolidayRequest(
            @NotNull LocalDate day,
            @NotBlank @Size(max = 80) String name,
            @Size(max = 40) String festivalGroup,
            @Size(max = 20) String holidayType,
            Long brandId) {
    }

    public record WeeklyOffRequest(
            @Size(max = 20) String rule,
            @Min(1) @Max(3) Integer offsPerWeek,
            @Size(max = 20) String preferredDays,
            Boolean flexible) {
    }

    public record BrandProcessSettingsRequest(
            @Min(1) Integer minHeadcount,
            Integer priority,
            Long operatingCalendarId,
            /** False stops new demand without deleting assignments or roster history. */
            Boolean active) {
    }

    public record BrandProcessCreateRequest(
            @NotNull Long brandId,
            @NotNull Long processId,
            @NotNull Long operatingCalendarId,
            @Min(1) Integer minHeadcount,
            Integer priority) {
    }

    public record CoverageOverrideRequest(
            @NotNull Long brandProcessId,
            @NotNull LocalDate day,
            @NotNull @Min(0) Integer requiredHeadcount,
            @Size(max = 255) String reason) {
    }

    public record EligibilityRequest(
            @NotNull Long employeeId,
            @NotNull Long processId,
            @Size(max = 20) String level) {
    }

    public record OperatingCalendarRequest(
            @NotBlank @Size(max = 24) String code,
            @NotBlank @Size(max = 60) String name,
            @NotNull @Min(1) @Max(127) Integer weekdayMask,
            Boolean worksOnPublicHoliday) {
    }

    public record CalendarImpact(
            Long calendarId,
            String code,
            String name,
            int brandProcessCount,
            java.util.List<Long> brandProcessIds,
            long publishedWorkingDays,
            java.util.List<String> warnings) {
    }
}
