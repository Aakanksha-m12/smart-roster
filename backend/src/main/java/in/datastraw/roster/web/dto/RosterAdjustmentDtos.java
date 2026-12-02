package in.datastraw.roster.web.dto;

import in.datastraw.roster.web.dto.RosterDtos.CellRow;
import in.datastraw.roster.web.dto.RosterDtos.ConflictDto;
import in.datastraw.roster.web.dto.RosterDtos.CoverageSummary;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/**
 * Requests and results for the two roster adjustments that are more than one cell:
 * moving a weekly off, and taking a comp-off credit.
 */
public final class RosterAdjustmentDtos {

    private RosterAdjustmentDtos() {
    }

    public record OffSwapRequest(
            @NotNull Long employeeId,
            @NotNull LocalDate fromDay,
            @NotNull LocalDate toDay,
            Integer rowVersion,
            @Size(max = 255) String note) {
    }

    public record OffSwapPreview(
            boolean feasible,
            String reason,
            Long brandProcessId,
            String brandProcessLabel,
            List<String> warnings) {
    }

    public record OffSwapResult(
            List<CellRow> cells,
            CoverageSummary coverage,
            int rowVersion,
            List<ConflictDto> conflicts) {
    }

    public record CompOffRequest(
            @NotNull Long employeeId,
            @NotNull LocalDate day,
            Integer rowVersion,
            @Size(max = 255) String note) {
    }

    public record CompOffCreditRequest(
            @NotNull Long employeeId,
            @NotNull LocalDate earnedOn,
            LocalDate expiresOn,
            @Size(max = 255) String note) {
    }

    public record CompOffCredit(
            Long id,
            Long employeeId,
            String employeeName,
            LocalDate earnedOn,
            String status,
            LocalDate availedOn,
            LocalDate expiresOn,
            String note) {
    }

    public record CompOffSummary(
            Long employeeId,
            int available,
            List<CompOffCredit> credits) {
    }
}
