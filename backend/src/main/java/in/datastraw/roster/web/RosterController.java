package in.datastraw.roster.web;

import in.datastraw.roster.service.ConflictService;
import in.datastraw.roster.service.CsvExportService;
import in.datastraw.roster.service.RosterAdjustmentService;
import in.datastraw.roster.service.RosterCommandService;
import in.datastraw.roster.service.RosterQueryService;
import in.datastraw.roster.service.RosterRepairService;
import in.datastraw.roster.service.XlsxExportService;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffRequest;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.OffSwapPreview;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.OffSwapRequest;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.OffSwapResult;
import in.datastraw.roster.web.dto.RosterDtos.CellEditRequest;
import in.datastraw.roster.web.dto.RosterDtos.CellEditResult;
import in.datastraw.roster.web.dto.RosterDtos.ConflictReport;
import in.datastraw.roster.web.dto.RosterDtos.CoverageReport;
import in.datastraw.roster.web.dto.RosterDtos.GenerateRequest;
import in.datastraw.roster.web.dto.RosterDtos.GenerateResult;
import in.datastraw.roster.web.dto.RosterDtos.RepairRequest;
import in.datastraw.roster.web.dto.RosterDtos.RepairResult;
import in.datastraw.roster.web.dto.RosterDtos.RosterSummary;
import in.datastraw.roster.web.dto.RosterDtos.RosterView;
import in.datastraw.roster.web.dto.RosterDtos.VersionDiff;
import jakarta.validation.Valid;
import java.time.YearMonth;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rosters")
public class RosterController {

    private final RosterQueryService rosterQuery;
    private final RosterCommandService rosterCommand;
    private final ConflictService conflictService;
    private final CsvExportService csvExport;
    private final XlsxExportService xlsxExport;
    private final RosterAdjustmentService adjustments;
    private final RosterRepairService repairs;

    public RosterController(RosterQueryService rosterQuery, RosterCommandService rosterCommand,
            ConflictService conflictService, CsvExportService csvExport,
            XlsxExportService xlsxExport, RosterAdjustmentService adjustments,
            RosterRepairService repairs) {
        this.rosterQuery = rosterQuery;
        this.rosterCommand = rosterCommand;
        this.conflictService = conflictService;
        this.csvExport = csvExport;
        this.xlsxExport = xlsxExport;
        this.adjustments = adjustments;
        this.repairs = repairs;
    }

    @GetMapping
    public List<RosterSummary> list() {
        return rosterQuery.list();
    }

    @GetMapping("/{month}")
    public RosterView get(@PathVariable String month,
            @RequestParam(required = false) Integer version) {
        return rosterQuery.get(MonthParser.parse(month), version);
    }

    @GetMapping("/{month}/versions")
    public List<RosterSummary> versions(@PathVariable String month) {
        return rosterQuery.versions(MonthParser.parse(month));
    }

    @GetMapping("/{month}/coverage")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public CoverageReport coverage(@PathVariable String month,
            @RequestParam(required = false) Integer version) {
        return rosterQuery.coverage(MonthParser.parse(month), version);
    }

    @GetMapping("/{month}/conflicts")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public ConflictReport conflicts(@PathVariable String month,
            @RequestParam(required = false) Integer version) {
        return conflictService.report(MonthParser.parse(month), version);
    }

    @GetMapping("/{month}/export.csv")
    public ResponseEntity<byte[]> exportCsv(@PathVariable String month,
            @RequestParam(required = false) Integer version) {
        CsvExportService.Export export = csvExport.export(MonthParser.parse(month), version);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(export.filename()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(export.content());
    }

    @GetMapping("/{month}/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(@PathVariable String month,
            @RequestParam(required = false) Integer version) {
        XlsxExportService.Export export = xlsxExport.export(MonthParser.parse(month), version);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(export.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(export.filename()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(export.content());
    }

    @PostMapping("/{month}/generate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<GenerateResult> generate(@PathVariable String month,
            @RequestBody(required = false) GenerateRequest request) {
        YearMonth parsed = MonthParser.parse(month);
        GenerateResult result = rosterCommand.generate(parsed,
                request == null ? null : request.seed());
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PatchMapping("/{month}/cells")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public CellEditResult editCell(@PathVariable String month,
            @RequestParam(required = false) Integer version,
            @Valid @RequestBody CellEditRequest request) {
        return rosterCommand.editCell(MonthParser.parse(month), version, request);
    }

    @PostMapping("/{month}/off-swap/preview")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public OffSwapPreview previewOffSwap(@PathVariable String month,
            @RequestParam(required = false) Integer version,
            @Valid @RequestBody OffSwapRequest request) {
        return adjustments.previewOffSwap(MonthParser.parse(month), version, request);
    }

    @PostMapping("/{month}/off-swap")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public OffSwapResult offSwap(@PathVariable String month,
            @RequestParam(required = false) Integer version,
            @Valid @RequestBody OffSwapRequest request) {
        return adjustments.offSwap(MonthParser.parse(month), version, request);
    }

    @PostMapping("/{month}/comp-off")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public CellEditResult takeCompOff(@PathVariable String month,
            @RequestParam(required = false) Integer version,
            @Valid @RequestBody CompOffRequest request) {
        return adjustments.takeCompOff(MonthParser.parse(month), version, request);
    }

    @PostMapping("/{month}/publish")
    @PreAuthorize("hasRole('ADMIN')")
    public RosterSummary publish(@PathVariable String month,
            @RequestParam(required = false) Integer version,
            @RequestParam(defaultValue = "false") boolean acknowledgeGaps,
            @RequestParam(required = false) String reason) {
        return rosterCommand.publish(MonthParser.parse(month), version, acknowledgeGaps, reason);
    }

    @PostMapping("/{month}/repair")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<RepairResult> repair(@PathVariable String month,
            @RequestParam(required = false) Integer fromVersion,
            @RequestBody(required = false) RepairRequest request) {
        RepairResult result = repairs.repair(MonthParser.parse(month), fromVersion,
                request == null ? null : request.reason());
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @GetMapping("/{month}/diff")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public VersionDiff diff(@PathVariable String month,
            @RequestParam(required = false) Integer fromVersion,
            @RequestParam(required = false) Integer toVersion) {
        return repairs.diff(MonthParser.parse(month), fromVersion, toVersion);
    }
}
