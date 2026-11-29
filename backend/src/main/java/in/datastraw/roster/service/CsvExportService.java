package in.datastraw.roster.service;

import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.web.dto.RosterDtos.BrandProcessRow;
import in.datastraw.roster.web.dto.RosterDtos.CellRow;
import in.datastraw.roster.web.dto.RosterDtos.CoverageReport;
import in.datastraw.roster.web.dto.RosterDtos.CoverageRow;
import in.datastraw.roster.web.dto.RosterDtos.EmployeeRow;
import in.datastraw.roster.web.dto.RosterDtos.RosterView;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Exports exactly what the caller is allowed to see.
 *
 * Every string cell passes through escape(), because a spreadsheet treats a leading
 * =, +, - or @ as a formula. Employee names are not attacker-controlled in this seed,
 * but the export path must not depend on that being true forever.
 */
@Service
public class CsvExportService {

    private static final DateTimeFormatter DAY_HEADER = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH);

    private final RosterQueryService rosterQuery;
    private final CurrentUserService currentUsers;

    public CsvExportService(RosterQueryService rosterQuery, CurrentUserService currentUsers) {
        this.rosterQuery = rosterQuery;
        this.currentUsers = currentUsers;
    }

    public Export export(YearMonth month, Integer version) {
        CurrentUser user = currentUsers.require();
        RosterView view = rosterQuery.get(month, version);
        CoverageReport coverage = user.isEmployee() ? null : rosterQuery.coverage(month, version);

        Map<Long, BrandProcessRow> brandProcessById = new HashMap<>();
        for (BrandProcessRow bp : view.brandProcesses()) {
            brandProcessById.put(bp.id(), bp);
        }
        Map<String, CellRow> cellIndex = RosterQueryService.indexCells(view.cells());
        Map<LocalDate, int[]> coverageByDay = new HashMap<>();
        if (coverage != null) {
            for (CoverageRow row : coverage.rows()) {
                int[] values = coverageByDay.computeIfAbsent(row.day(), key -> new int[2]);
                values[0] += row.required();
                values[1] += row.covered();
            }
        }

        StringBuilder csv = new StringBuilder(32_768);
        csv.append('\uFEFF');

        List<String> header = new java.util.ArrayList<>();
        header.add("Employee Code");
        header.add("Employee Name");
        header.add("Pod");
        header.add("Role");
        for (LocalDate day : view.days()) {
            header.add(DAY_HEADER.format(day));
        }
        row(csv, header);

        for (EmployeeRow employee : view.employees()) {
            String[] values = new String[4 + view.days().size()];
            values[0] = employee.code();
            values[1] = employee.fullName();
            values[2] = employee.podName();
            values[3] = employee.roleTitle();
            for (int i = 0; i < view.days().size(); i++) {
                LocalDate day = view.days().get(i);
                CellRow cell = cellIndex.get(employee.id() + "|" + day);
                values[4 + i] = formatCell(cell, brandProcessById);
            }
            row(csv, List.of(values));
        }

        if (coverage != null) {
            csv.append("\r\n");
            String[] required = new String[4 + view.days().size()];
            String[] covered = new String[4 + view.days().size()];
            String[] deficit = new String[4 + view.days().size()];
            required[0] = "SUMMARY";
            required[1] = "Required";
            covered[1] = "Covered";
            deficit[1] = "Deficit";
            for (int i = 0; i < view.days().size(); i++) {
                int[] values = coverageByDay.getOrDefault(view.days().get(i), new int[2]);
                required[4 + i] = Integer.toString(values[0]);
                covered[4 + i] = Integer.toString(values[1]);
                deficit[4 + i] = Integer.toString(Math.max(0, values[0] - values[1]));
            }
            row(csv, java.util.Arrays.asList(required));
            row(csv, java.util.Arrays.asList(covered));
            row(csv, java.util.Arrays.asList(deficit));
        }

        String filename = "roster-" + view.month() + "-v" + view.version() + ".csv";
        return new Export(filename, csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String formatCell(CellRow cell, Map<Long, BrandProcessRow> brandProcessById) {
        if (cell == null) {
            return "-";
        }
        if (!"WORKING".equals(cell.status())) {
            return cell.status();
        }
        BrandProcessRow bp = brandProcessById.get(cell.brandProcessId());
        if (bp == null) {
            return "WORKING";
        }
        return "WORKING " + bp.brandCode() + "/" + bp.processCode();
    }

    private static void row(StringBuilder csv, List<String> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                csv.append(',');
            }
            csv.append(escape(values.get(i)));
        }
        csv.append("\r\n");
    }

    /** Public so the injection rule has a direct unit test. */
    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        String safe = value;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@'
                    || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            safe = "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    public record Export(String filename, byte[] content) {
    }
}
