package in.datastraw.roster.service;

import in.datastraw.roster.domain.PublicHoliday;
import in.datastraw.roster.repository.PublicHolidayRepository;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.RosterDtos.BrandProcessRow;
import in.datastraw.roster.web.dto.RosterDtos.CellRow;
import in.datastraw.roster.web.dto.RosterDtos.CoverageReport;
import in.datastraw.roster.web.dto.RosterDtos.CoverageRow;
import in.datastraw.roster.web.dto.RosterDtos.EmployeeRow;
import in.datastraw.roster.web.dto.RosterDtos.RosterView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Writes the same grid the screen shows as a real workbook.
 *
 * This is deliberately not a CSV with an .xlsx extension: the header row is frozen,
 * weekend and holiday columns are shaded, the coverage footer is formatted, and the
 * workbook opens without an import wizard. The values are written as strings, so a name
 * that begins with {@code =} is stored as text rather than evaluated as a formula.
 */
@Service
public class XlsxExportService {

    private static final DateTimeFormatter DAY_HEADER = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH);
    private static final String CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final RosterQueryService rosterQuery;
    private final CurrentUserService currentUsers;
    private final PublicHolidayRepository holidays;

    public XlsxExportService(RosterQueryService rosterQuery, CurrentUserService currentUsers,
            PublicHolidayRepository holidays) {
        this.rosterQuery = rosterQuery;
        this.currentUsers = currentUsers;
        this.holidays = holidays;
    }

    public Export export(YearMonth month, Integer version) {
        CurrentUser user = currentUsers.require();
        RosterView view = rosterQuery.get(month, version);
        CoverageReport coverage = user.isEmployee() ? null : rosterQuery.coverage(month, version);

        Map<Long, BrandProcessRow> brandProcessById = new HashMap<>();
        for (BrandProcessRow brandProcess : view.brandProcesses()) {
            brandProcessById.put(brandProcess.id(), brandProcess);
        }
        Map<String, CellRow> cellIndex = RosterQueryService.indexCells(view.cells());
        Map<LocalDate, String> holidayByDay = holidayNames(view.days());
        Map<LocalDate, int[]> coverageByDay = coverageByDay(coverage);

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet(month.toString());
            Styles styles = new Styles(workbook);

            writeHeader(sheet, styles, view);
            int rowIndex = 1;
            writeHolidayBand(sheet, styles, view, holidayByDay, rowIndex++);
            writeEmployees(sheet, styles, view, brandProcessById, cellIndex, holidayByDay, rowIndex);
            rowIndex += view.employees().size();

            if (coverage != null) {
                rowIndex++;
                writeCoverage(sheet, styles, view, coverageByDay, rowIndex);
            }

            sheet.createFreezePane(4, 2);
            sheet.setAutoFilter(new CellRangeAddress(0, 0, 0, 3 + view.days().size()));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            String filename = "roster-" + view.month() + "-v" + view.version() + ".xlsx";
            return new Export(filename, CONTENT_TYPE, out.toByteArray());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not build the Excel export");
        }
    }

    private void writeHeader(Sheet sheet, Styles styles, RosterView view) {
        Row header = sheet.createRow(0);
        header.setHeightInPoints(30);
        String[] labels = {"Employee code", "Employee name", "Pod", "Role"};
        for (int i = 0; i < labels.length; i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(labels[i]);
            cell.setCellStyle(styles.header);
        }
        for (int i = 0; i < view.days().size(); i++) {
            LocalDate day = view.days().get(i);
            Cell cell = header.createCell(4 + i);
            cell.setCellValue(DAY_HEADER.format(day));
            cell.setCellStyle(styles.header);
        }
        sheet.setColumnWidth(0, 14 * 256);
        sheet.setColumnWidth(1, 26 * 256);
        sheet.setColumnWidth(2, 18 * 256);
        sheet.setColumnWidth(3, 22 * 256);
        for (int i = 0; i < view.days().size(); i++) {
            sheet.setColumnWidth(4 + i, 13 * 256);
        }
    }

    private void writeHolidayBand(Sheet sheet, Styles styles, RosterView view,
            Map<LocalDate, String> holidayByDay, int rowIndex) {
        Row band = sheet.createRow(rowIndex);
        band.setHeightInPoints(18);
        Cell label = band.createCell(3);
        label.setCellValue("Holidays");
        label.setCellStyle(styles.bandLabel);
        for (int i = 0; i < view.days().size(); i++) {
            LocalDate day = view.days().get(i);
            String name = holidayByDay.get(day);
            Cell cell = band.createCell(4 + i);
            cell.setCellValue(name == null ? "" : name);
            cell.setCellStyle(name == null ? styles.bandEmpty : styles.holiday);
        }
    }

    private void writeEmployees(Sheet sheet, Styles styles, RosterView view,
            Map<Long, BrandProcessRow> brandProcessById, Map<String, CellRow> cellIndex,
            Map<LocalDate, String> holidayByDay, int startRow) {
        for (int r = 0; r < view.employees().size(); r++) {
            EmployeeRow employee = view.employees().get(r);
            Row row = sheet.createRow(startRow + r);
            row.createCell(0).setCellValue(employee.code() == null ? "" : employee.code());
            row.createCell(1).setCellValue(employee.fullName() == null ? "" : employee.fullName());
            row.createCell(2).setCellValue(employee.podName() == null ? "" : employee.podName());
            row.createCell(3).setCellValue(employee.roleTitle() == null ? "" : employee.roleTitle());
            for (int i = 0; i < view.days().size(); i++) {
                LocalDate day = view.days().get(i);
                CellRow cell = cellIndex.get(employee.id() + "|" + day);
                Cell target = row.createCell(4 + i);
                target.setCellValue(cellValue(cell, brandProcessById));
                if (holidayByDay.containsKey(day)) {
                    target.setCellStyle(styles.holidayData);
                } else if (isWeekend(day)) {
                    target.setCellStyle(styles.weekendData);
                } else {
                    target.setCellStyle(styles.data);
                }
            }
        }
    }

    private void writeCoverage(Sheet sheet, Styles styles, RosterView view,
            Map<LocalDate, int[]> coverageByDay, int startRow) {
        Row required = sheet.createRow(startRow);
        Row covered = sheet.createRow(startRow + 1);
        Row deficit = sheet.createRow(startRow + 2);
        required.createCell(1).setCellValue("Required");
        covered.createCell(1).setCellValue("Covered");
        deficit.createCell(1).setCellValue("Deficit");
        required.getCell(1).setCellStyle(styles.footerLabel);
        covered.getCell(1).setCellStyle(styles.footerLabel);
        deficit.getCell(1).setCellStyle(styles.footerLabel);

        for (int i = 0; i < view.days().size(); i++) {
            int[] values = coverageByDay.getOrDefault(view.days().get(i), new int[2]);
            int missing = Math.max(0, values[0] - values[1]);
            Cell requiredCell = required.createCell(4 + i);
            requiredCell.setCellValue(values[0]);
            requiredCell.setCellStyle(styles.footer);
            Cell coveredCell = covered.createCell(4 + i);
            coveredCell.setCellValue(values[1]);
            coveredCell.setCellStyle(styles.footer);
            Cell deficitCell = deficit.createCell(4 + i);
            deficitCell.setCellValue(missing);
            deficitCell.setCellStyle(missing > 0 ? styles.footerBad : styles.footer);
        }
    }

    private Map<LocalDate, String> holidayNames(List<LocalDate> days) {
        if (days.isEmpty()) {
            return Map.of();
        }
        LocalDate first = days.get(0);
        LocalDate last = days.get(days.size() - 1);
        Map<LocalDate, String> names = new HashMap<>();
        for (PublicHoliday holiday : holidays.findByDayBetweenOrderByDayAsc(first, last)) {
            names.merge(holiday.getDay(), holiday.getName(), (a, b) -> a + " / " + b);
        }
        return names;
    }

    private static Map<LocalDate, int[]> coverageByDay(CoverageReport coverage) {
        Map<LocalDate, int[]> totals = new HashMap<>();
        if (coverage == null) {
            return totals;
        }
        for (CoverageRow row : coverage.rows()) {
            int[] values = totals.computeIfAbsent(row.day(), key -> new int[2]);
            values[0] += row.required();
            values[1] += row.covered();
        }
        return totals;
    }

    private static String cellValue(CellRow cell, Map<Long, BrandProcessRow> brandProcessById) {
        if (cell == null) {
            return "-";
        }
        if (!"WORKING".equals(cell.status())) {
            return cell.status();
        }
        BrandProcessRow brandProcess = brandProcessById.get(cell.brandProcessId());
        if (brandProcess == null) {
            return "WORKING";
        }
        return "WORKING " + brandProcess.brandCode() + "/" + brandProcess.processCode();
    }

    private static boolean isWeekend(LocalDate day) {
        return day.getDayOfWeek().getValue() >= 6;
    }

    /** Styles are created once per workbook; a CellStyle belongs to one workbook only. */
    private static final class Styles {
        private final CellStyle header;
        private final CellStyle data;
        private final CellStyle weekendData;
        private final CellStyle holiday;
        private final CellStyle holidayData;
        private final CellStyle bandLabel;
        private final CellStyle bandEmpty;
        private final CellStyle footer;
        private final CellStyle footerLabel;
        private final CellStyle footerBad;

        private Styles(XSSFWorkbook workbook) {
            Font boldWhite = workbook.createFont();
            boldWhite.setBold(true);
            boldWhite.setColor(IndexedColors.WHITE.getIndex());
            header = workbook.createCellStyle();
            header.setFont(boldWhite);
            header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setAlignment(HorizontalAlignment.CENTER);
            header.setVerticalAlignment(VerticalAlignment.CENTER);
            header.setBorderBottom(BorderStyle.THIN);

            data = workbook.createCellStyle();
            data.setAlignment(HorizontalAlignment.CENTER);
            data.setBorderBottom(BorderStyle.HAIR);

            weekendData = workbook.createCellStyle();
            weekendData.cloneStyleFrom(data);
            weekendData.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            weekendData.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            holiday = workbook.createCellStyle();
            holiday.setFillForegroundColor(IndexedColors.LAVENDER.getIndex());
            holiday.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            holiday.setAlignment(HorizontalAlignment.CENTER);
            holiday.setBorderBottom(BorderStyle.HAIR);

            holidayData = workbook.createCellStyle();
            holidayData.cloneStyleFrom(data);
            holidayData.setFillForegroundColor(IndexedColors.LAVENDER.getIndex());
            holidayData.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            bandLabel = workbook.createCellStyle();
            Font bandFont = workbook.createFont();
            bandFont.setItalic(true);
            bandFont.setColor(IndexedColors.GREY_50_PERCENT.getIndex());
            bandLabel.setFont(bandFont);
            bandLabel.setAlignment(HorizontalAlignment.RIGHT);

            bandEmpty = workbook.createCellStyle();
            bandEmpty.setBorderBottom(BorderStyle.HAIR);

            footer = workbook.createCellStyle();
            footer.setAlignment(HorizontalAlignment.CENTER);
            footer.setBorderTop(BorderStyle.THIN);

            footerLabel = workbook.createCellStyle();
            Font footerFont = workbook.createFont();
            footerFont.setBold(true);
            footerLabel.setFont(footerFont);
            footerLabel.setAlignment(HorizontalAlignment.RIGHT);
            footerLabel.setBorderTop(BorderStyle.THIN);

            footerBad = workbook.createCellStyle();
            Font badFont = workbook.createFont();
            badFont.setBold(true);
            badFont.setColor(IndexedColors.RED.getIndex());
            footerBad.setFont(badFont);
            footerBad.setAlignment(HorizontalAlignment.CENTER);
            footerBad.setBorderTop(BorderStyle.THIN);
        }
    }

    public record Export(String filename, String contentType, byte[] content) {
    }
}
