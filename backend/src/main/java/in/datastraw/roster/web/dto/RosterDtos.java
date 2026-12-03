package in.datastraw.roster.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class RosterDtos {

    private RosterDtos() {
    }

    public record RosterSummary(
            Long id,
            String month,
            Integer version,
            String status,
            Long score,
            Integer gapLowerBound,
            Integer rowVersion,
            LocalDateTime generatedAt,
            LocalDateTime publishedAt) {
    }

    /**
     * A roster-safe employee row. Contact details are only filled for an administrator
     * reading master data, so the roster view never leaks them to a pod lead or employee.
     */
    public record EmployeeRow(
            Long id,
            String code,
            String fullName,
            Long podId,
            String podName,
            String roleTitle,
            String status,
            String brands,
            String email,
            String employmentType,
            LocalDate joinedOn) {

        public EmployeeRow(Long id, String code, String fullName, Long podId, String podName,
                String roleTitle, String status) {
            this(id, code, fullName, podId, podName, roleTitle, status, null, null, null, null);
        }

        /** Roster caller that also supplies the derived brand list. */
        public EmployeeRow(Long id, String code, String fullName, Long podId, String podName,
                String roleTitle, String status, String brands) {
            this(id, code, fullName, podId, podName, roleTitle, status, brands, null, null, null);
        }

        /** Existing master-data caller without the derived brand list. */
        public EmployeeRow(Long id, String code, String fullName, Long podId, String podName,
                String roleTitle, String status, String email, String employmentType,
                LocalDate joinedOn) {
            this(id, code, fullName, podId, podName, roleTitle, status, null, email,
                    employmentType, joinedOn);
        }
    }

    public record BrandProcessRow(
            Long id,
            Long brandId,
            String brandCode,
            String brandName,
            Long processId,
            String processCode,
            String processName,
            Integer minHeadcount,
            Integer priority,
            String calendarCode,
            String calendarName,
            Boolean active) {

        /** Existing callers that predate the demand on/off switch. */
        public BrandProcessRow(Long id, Long brandId, String brandCode, String brandName,
                Long processId, String processCode, String processName, Integer minHeadcount,
                Integer priority, String calendarCode, String calendarName) {
            this(id, brandId, brandCode, brandName, processId, processCode, processName,
                    minHeadcount, priority, calendarCode, calendarName, Boolean.TRUE);
        }
    }

    public record CellRow(
            Long employeeId,
            LocalDate day,
            String status,
            Long brandProcessId,
            Boolean relief,
            Boolean locked,
            String note) {

        /** Existing callers build a cell without relief or lock metadata. */
        public CellRow(Long employeeId, LocalDate day, String status, Long brandProcessId) {
            this(employeeId, day, status, brandProcessId, null, null, null);
        }
    }

    public record CoverageSummary(
            int required,
            int covered,
            int deficit,
            int openSlots,
            int gapDays) {
    }

    public record RosterView(
            Long id,
            String month,
            Integer version,
            String status,
            Long score,
            Integer gapLowerBound,
            Long seed,
            String configHash,
            boolean configDrift,
            Integer rowVersion,
            LocalDateTime generatedAt,
            LocalDateTime publishedAt,
            List<LocalDate> days,
            List<EmployeeRow> employees,
            List<BrandProcessRow> brandProcesses,
            List<CellRow> cells,
            CoverageSummary coverage) {
    }

    public record CoverageRow(
            Long brandProcessId,
            String brandCode,
            String brandName,
            String processCode,
            String processName,
            LocalDate day,
            int required,
            int covered,
            int deficit) {
    }

    public record BrandProcessCoverage(
            Long brandProcessId,
            String label,
            int required,
            int covered,
            int deficit,
            int openDays,
            int gapDays) {
    }

    public record CoverageReport(
            Long rosterId,
            String month,
            Integer version,
            CoverageSummary summary,
            List<CoverageRow> rows,
            List<BrandProcessCoverage> byBrandProcess) {
    }

    public record ConflictDto(
            String type,
            String severity,
            LocalDate day,
            Long employeeId,
            String employeeName,
            Long brandProcessId,
            String brandProcessLabel,
            int count,
            String message,
            String suggestion,
            boolean blocker) {
    }

    public record ConflictSummary(
            int total,
            int blockers,
            int high,
            int medium,
            int low) {
    }

    public record ConflictReport(
            Long rosterId,
            String month,
            Integer version,
            boolean configDrift,
            ConflictSummary summary,
            List<ConflictDto> conflicts) {
    }

    public record GenerateRequest(Long seed) {
    }

    public record GenerateResult(
            Long rosterId,
            String month,
            Integer version,
            Long seed,
            int dayRows,
            int coverageRows,
            long score,
            Integer gapLowerBound,
            int uncoveredPersonDays) {
    }

    public record CellEditRequest(
            @NotNull Long employeeId,
            @NotNull LocalDate day,
            @NotBlank @Size(max = 20) String status,
            Long brandProcessId,
            @NotNull Integer rowVersion,
            @Size(max = 255) String note) {
    }

    public record CellEditResult(
            CellRow cell,
            CoverageSummary coverage,
            Integer rowVersion,
            List<ConflictDto> conflicts) {
    }

    // ------------------------------------------------------- repair and diff

    public record RepairRequest(
            @Size(max = 255) String reason,
            Long seed) {
    }

    public record DiffCell(
            Long employeeId,
            String employeeName,
            LocalDate day,
            String beforeStatus,
            String afterStatus,
            Long beforeBrandProcessId,
            Long afterBrandProcessId,
            String change) {
    }

    public record VersionDiff(
            Long beforeRosterId,
            Integer beforeVersion,
            Long afterRosterId,
            Integer afterVersion,
            CoverageSummary beforeCoverage,
            CoverageSummary afterCoverage,
            int changedCells,
            List<DiffCell> changes,
            List<String> summary,
            ConflictSummary afterConflicts) {
    }

    public record RepairResult(
            RosterSummary roster,
            VersionDiff diff) {
    }
}
