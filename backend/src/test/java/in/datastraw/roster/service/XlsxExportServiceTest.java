package in.datastraw.roster.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import in.datastraw.roster.domain.PublicHoliday;
import in.datastraw.roster.repository.PublicHolidayRepository;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.web.dto.RosterDtos.BrandProcessRow;
import in.datastraw.roster.web.dto.RosterDtos.CellRow;
import in.datastraw.roster.web.dto.RosterDtos.CoverageReport;
import in.datastraw.roster.web.dto.RosterDtos.CoverageRow;
import in.datastraw.roster.web.dto.RosterDtos.CoverageSummary;
import in.datastraw.roster.web.dto.RosterDtos.EmployeeRow;
import in.datastraw.roster.web.dto.RosterDtos.RosterView;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/**
 * The export must be a real workbook, not a CSV wearing an .xlsx extension, and a
 * value that looks like a formula must stay text so opening the file is not code
 * execution.
 */
class XlsxExportServiceTest {

    private static final LocalDate DAY_ONE = LocalDate.of(2026, 12, 1);
    private static final LocalDate DAY_TWO = LocalDate.of(2026, 12, 2);

    @Test
    void writesAWorkbookWithHolidayBandCoverageAndLiteralText() throws Exception {
        RosterQueryService rosterQuery = mock(RosterQueryService.class);
        CurrentUserService currentUsers = mock(CurrentUserService.class);
        PublicHolidayRepository holidays = mock(PublicHolidayRepository.class);

        when(currentUsers.require()).thenReturn(new CurrentUser(1L, "admin@datastraw.in",
                "Admin", "ADMIN", null, null));

        BrandProcessRow brandProcess = new BrandProcessRow(10L, 1L, "AURELIA", "Aurelia",
                2L, "NDR", "Nordic Renewals", 1, 1, "5D", "Five day");
        EmployeeRow employee = new EmployeeRow(7L, "E007", "=HYPERLINK(\"http://x\")",
                3L, "Pod Alpha", "Associate", "ACTIVE");

        RosterView view = new RosterView(99L, "2026-12", 1, "DRAFT", 5L, 0, 42L,
                "hash", false, 0, null, null,
                List.of(DAY_ONE, DAY_TWO), List.of(employee), List.of(brandProcess),
                List.of(new CellRow(7L, DAY_ONE, "WORKING", 10L),
                        new CellRow(7L, DAY_TWO, "WEEKLY_OFF", null)),
                new CoverageSummary(2, 1, 1, 1, 1));

        CoverageReport coverage = new CoverageReport(99L, "2026-12", 1,
                new CoverageSummary(2, 1, 1, 1, 1),
                List.of(new CoverageRow(10L, "AURELIA", "Aurelia", "NDR", "Nordic Renewals",
                        DAY_ONE, 1, 1, 0),
                        new CoverageRow(10L, "AURELIA", "Aurelia", "NDR", "Nordic Renewals",
                                DAY_TWO, 1, 0, 1)),
                List.of());

        when(rosterQuery.get(YearMonth.of(2026, 12), 1)).thenReturn(view);
        when(rosterQuery.coverage(YearMonth.of(2026, 12), 1)).thenReturn(coverage);

        PublicHoliday holiday = mock(PublicHoliday.class);
        when(holiday.getDay()).thenReturn(DAY_TWO);
        when(holiday.getName()).thenReturn("Founder's Day");
        when(holidays.findByDayBetweenOrderByDayAsc(any(), any())).thenReturn(List.of(holiday));

        XlsxExportService service = new XlsxExportService(rosterQuery, currentUsers, holidays);
        XlsxExportService.Export export = service.export(YearMonth.of(2026, 12), 1);

        assertThat(export.filename()).isEqualTo("roster-2026-12-v1.xlsx");
        assertThat(export.content()).isNotEmpty();
        assertThat(export.contentType())
                .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(export.content()))) {
            Sheet sheet = workbook.getSheet("2026-12");
            assertThat(sheet).isNotNull();

            // Header row: four label columns plus one column per day.
            Row header = sheet.getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("Employee code");
            assertThat(header.getCell(4).getStringCellValue()).isEqualTo("01 Dec");

            // Holiday band is the row below the header.
            Row band = sheet.getRow(1);
            assertThat(band.getCell(4).getStringCellValue()).isEmpty();
            assertThat(band.getCell(5).getStringCellValue()).isEqualTo("Founder's Day");

            // A formula-looking name is stored as a string, never as a formula.
            Row employeeRow = sheet.getRow(2);
            Cell name = employeeRow.getCell(1);
            assertThat(name.getCellType()).isEqualTo(CellType.STRING);
            assertThat(name.getStringCellValue()).isEqualTo("=HYPERLINK(\"http://x\")");

            // Working days are credited to the brand/process; off days are labelled.
            assertThat(employeeRow.getCell(4).getStringCellValue())
                    .isEqualTo("WORKING AURELIA/NDR");
            assertThat(employeeRow.getCell(5).getStringCellValue()).isEqualTo("WEEKLY_OFF");

            // Coverage footer repeats required / covered / deficit.
            Row required = sheet.getRow(4);
            Row covered = sheet.getRow(5);
            Row deficit = sheet.getRow(6);
            assertThat(required.getCell(1).getStringCellValue()).isEqualTo("Required");
            assertThat(required.getCell(5).getNumericCellValue()).isEqualTo(1);
            assertThat(covered.getCell(5).getNumericCellValue()).isZero();
            assertThat(deficit.getCell(5).getNumericCellValue()).isEqualTo(1);
        }
    }
}
