package in.datastraw.roster.web.dto;

import in.datastraw.roster.web.dto.RosterDtos.BrandProcessRow;
import in.datastraw.roster.web.dto.RosterDtos.EmployeeRow;
import java.time.LocalDate;
import java.util.List;

public final class MasterDataDtos {

    private MasterDataDtos() {
    }

    public record PodRow(
            Long id,
            String name,
            String description,
            Long leadEmployeeId) {
    }

    public record BrandRow(
            Long id,
            String code,
            String name,
            Long owningPodId,
            String timezone,
            String status) {
    }

    public record ProcessRow(
            Long id,
            String code,
            String name,
            String description) {
    }

    public record CalendarRow(
            Long id,
            String code,
            String name,
            Integer weekdayMask,
            Boolean worksOnPublicHoliday) {
    }

    public record AssignmentRow(
            Long id,
            Long employeeId,
            Long brandProcessId,
            Integer allocationPct,
            Boolean primary,
            LocalDate effectiveFrom,
            LocalDate effectiveTo) {
    }

    public record WeeklyOffRow(
            Long employeeId,
            String rule,
            Integer offsPerWeek,
            String preferredDays,
            Boolean flexible) {
    }

    public record HolidayRow(
            Long id,
            LocalDate day,
            String name,
            String festivalGroup,
            String holidayType,
            Long brandId) {
    }

    public record MasterData(
            List<PodRow> pods,
            List<BrandRow> brands,
            List<ProcessRow> processes,
            List<BrandProcessRow> brandProcesses,
            List<EmployeeRow> employees,
            List<AssignmentRow> assignments,
            List<CalendarRow> calendars,
            List<WeeklyOffRow> weeklyOffPolicies,
            List<HolidayRow> holidays) {
    }
}
