package in.datastraw.roster.service;

import in.datastraw.roster.domain.Assignment;
import in.datastraw.roster.domain.Brand;
import in.datastraw.roster.domain.BrandProcess;
import in.datastraw.roster.domain.BusinessProcess;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.OperatingCalendar;
import in.datastraw.roster.domain.Pod;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterCoverage;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.repository.RosterCoverageRepository;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.RosterDtos.BrandProcessCoverage;
import in.datastraw.roster.web.dto.RosterDtos.BrandProcessRow;
import in.datastraw.roster.web.dto.RosterDtos.CellRow;
import in.datastraw.roster.web.dto.RosterDtos.CoverageReport;
import in.datastraw.roster.web.dto.RosterDtos.CoverageRow;
import in.datastraw.roster.web.dto.RosterDtos.CoverageSummary;
import in.datastraw.roster.web.dto.RosterDtos.EmployeeRow;
import in.datastraw.roster.web.dto.RosterDtos.RosterSummary;
import in.datastraw.roster.web.dto.RosterDtos.RosterView;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RosterQueryService {

    private static final Logger log = LoggerFactory.getLogger(RosterQueryService.class);

    private final RosterRepository rosters;
    private final RosterDayRepository rosterDays;
    private final RosterCoverageRepository coverage;
    private final MasterDataLookup lookup;
    private final CurrentUserService currentUsers;
    private final EngineInputAssembler assembler;

    public RosterQueryService(RosterRepository rosters, RosterDayRepository rosterDays,
            RosterCoverageRepository coverage, MasterDataLookup lookup,
            CurrentUserService currentUsers, EngineInputAssembler assembler) {
        this.rosters = rosters;
        this.rosterDays = rosterDays;
        this.coverage = coverage;
        this.lookup = lookup;
        this.currentUsers = currentUsers;
        this.assembler = assembler;
    }

    @Transactional(readOnly = true)
    public List<RosterSummary> list() {
        CurrentUser user = currentUsers.require();
        return rosters.findAllByOrderByRosterMonthDescVersionDesc().stream()
                .filter(roster -> !user.isEmployee() || "PUBLISHED".equals(roster.getStatus()))
                .map(this::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RosterSummary> versions(YearMonth month) {
        CurrentUser user = currentUsers.require();
        return rosters.findByRosterMonthOrderByVersionDesc(month.toString()).stream()
                .filter(roster -> !user.isEmployee() || "PUBLISHED".equals(roster.getStatus()))
                .map(this::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public RosterView get(YearMonth month, Integer version) {
        CurrentUser user = currentUsers.require();
        Roster roster = resolve(month, version);
        MasterDataLookup.Snapshot snapshot = lookup.load(user);

        List<RosterDay> days = rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(roster.getId());
        Set<Long> usedBrandProcessIds = days.stream()
                .map(RosterDay::getBrandProcessId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        List<CellRow> cells = days.stream()
                .filter(day -> snapshot.visibleEmployeeIds().contains(day.getEmployeeId()))
                .map(day -> new CellRow(day.getEmployeeId(), day.getDay(), day.getStatus(),
                        day.getBrandProcessId(), day.getRelief(), day.getLocked(), day.getNote()))
                .toList();

        Set<Long> rosteredEmployeeIds = days.stream()
                .map(RosterDay::getEmployeeId)
                .collect(java.util.stream.Collectors.toSet());
        List<EmployeeRow> employees = snapshot.visibleEmployeesSorted().stream()
                .filter(employee -> rosteredEmployeeIds.contains(employee.getId()))
                .map(employee -> toEmployeeRow(employee, snapshot))
                .toList();

        List<BrandProcessRow> brandProcesses = snapshot.brandProcesses().stream()
                .filter(bp -> Boolean.TRUE.equals(bp.getActive())
                        || usedBrandProcessIds.contains(bp.getId()))
                .sorted(Comparator.comparing(BrandProcess::getId))
                .map(bp -> toBrandProcessRow(bp, snapshot))
                .toList();

        CoverageSummary summary = null;
        if (!user.isEmployee()) {
            summary = summarise(visibleCoverage(roster.getId(), snapshot));
        }

        return new RosterView(
                roster.getId(),
                roster.getRosterMonth(),
                roster.getVersion(),
                roster.getStatus(),
                roster.getScore(),
                roster.getGapLowerBound(),
                roster.getSeed(),
                roster.getConfigHash(),
                configDrift(roster),
                roster.getRowVersion(),
                roster.getGeneratedAt(),
                roster.getPublishedAt(),
                month.atDay(1).datesUntil(month.plusMonths(1).atDay(1)).toList(),
                employees,
                brandProcesses,
                cells,
                summary);
    }

    @Transactional(readOnly = true)
    public CoverageReport coverage(YearMonth month, Integer version) {
        CurrentUser user = currentUsers.require();
        Roster roster = resolve(month, version);
        MasterDataLookup.Snapshot snapshot = lookup.load(user);

        List<RosterCoverage> visible = visibleCoverage(roster.getId(), snapshot);
        List<CoverageRow> rows = visible.stream()
                .map(row -> {
                    BrandProcess bp = snapshot.brandProcessById().get(row.getBrandProcessId());
                    Brand brand = bp == null ? null : snapshot.brandById().get(bp.getBrandId());
                    BusinessProcess process = bp == null ? null : snapshot.processById().get(bp.getProcessId());
                    int required = row.getRequiredHeadcount();
                    return new CoverageRow(
                            row.getBrandProcessId(),
                            brand == null ? null : brand.getCode(),
                            brand == null ? null : brand.getName(),
                            process == null ? null : process.getCode(),
                            process == null ? null : process.getName(),
                            row.getDay(),
                            required,
                            filledSlots(row),
                            row.deficit());
                })
                .toList();

        Map<Long, int[]> aggregates = new LinkedHashMap<>();
        for (RosterCoverage row : visible) {
            int[] values = aggregates.computeIfAbsent(row.getBrandProcessId(), key -> new int[5]);
            values[0] += row.getRequiredHeadcount();
            values[1] += filledSlots(row);
            values[2] += row.deficit();
            if (row.getRequiredHeadcount() > 0) {
                values[3]++;
            }
            if (row.deficit() > 0) {
                values[4]++;
            }
        }
        List<BrandProcessCoverage> byBrandProcess = new ArrayList<>();
        for (Map.Entry<Long, int[]> entry : aggregates.entrySet()) {
            int[] values = entry.getValue();
            byBrandProcess.add(new BrandProcessCoverage(
                    entry.getKey(),
                    snapshot.brandProcessLabel().getOrDefault(entry.getKey(), "Brand-process " + entry.getKey()),
                    values[0], values[1], values[2], values[3], values[4]));
        }
        byBrandProcess.sort(Comparator.comparing(BrandProcessCoverage::label));

        return new CoverageReport(roster.getId(), roster.getRosterMonth(), roster.getVersion(),
                summarise(visible), rows, byBrandProcess);
    }

    /**
     * Resolves the roster the caller asked for.
     *
     * An employee may only ever see a published roster. Without this filter a draft -
     * which contains an unfinished plan, other people's cells and coverage data - would
     * be readable by anyone with a login. When no version is named, an employee gets the
     * latest published version even if a newer draft exists, so planning in private does
     * not hide the last approved schedule.
     */
    @Transactional(readOnly = true)
    public Roster resolve(YearMonth month, Integer version) {
        CurrentUser user = currentUsers.require();
        if (version == null) {
            return rosters.findByRosterMonthOrderByVersionDesc(month.toString()).stream()
                    .filter(candidate -> !user.isEmployee()
                            || "PUBLISHED".equals(candidate.getStatus()))
                    .findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                            user.isEmployee()
                                    ? "No published roster for " + month
                                    : "No roster has been generated for " + month));
        }
        Roster roster = rosters.findByRosterMonthAndVersion(month.toString(), version)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "No version " + version + " for " + month));
        if (user.isEmployee() && !"PUBLISHED".equals(roster.getStatus())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No published roster for " + month);
        }
        return roster;
    }

    public List<RosterCoverage> visibleCoverage(long rosterId, MasterDataLookup.Snapshot snapshot) {
        return coverage.findByRosterIdOrderByDayAscBrandProcessIdAsc(rosterId).stream()
                .filter(row -> snapshot.visibleBrandProcessIds().contains(row.getBrandProcessId()))
                /*
                 * A brand-process the brand has stopped buying must not count against
                 * coverage, even on a draft generated before the Demand toggle was
                 * flipped. The persisted row stays for history, but the live report hides
                 * it, so the card and the conflict report agree immediately.
                 */
                .filter(row -> {
                    BrandProcess bp = snapshot.brandProcessById().get(row.getBrandProcessId());
                    return bp != null && Boolean.TRUE.equals(bp.getActive());
                })
                .toList();
    }

    public CoverageSummary summarise(List<RosterCoverage> rows) {
        int required = 0;
        int covered = 0;
        int deficit = 0;
        int openSlots = 0;
        int gapDays = 0;
        for (RosterCoverage row : rows) {
            required += row.getRequiredHeadcount();
            covered += filledSlots(row);
            deficit += row.deficit();
            if (row.getRequiredHeadcount() > 0) {
                openSlots++;
            }
            if (row.deficit() > 0) {
                gapDays++;
            }
        }
        return new CoverageSummary(required, covered, deficit, openSlots, gapDays);
    }

    /**
     * Slots that are actually filled, not people assigned.
     *
     * A person working a brand-day can credit several processes of the same brand, so the
     * raw covered count can be higher than the requirement for that process. Overstaffing
     * one process must never offset a gap on another, and the headline percentage must
     * not exceed 100. Cap each row at its requirement before summing.
     */
    private static int filledSlots(RosterCoverage row) {
        return Math.min(row.getCovered(), row.getRequiredHeadcount());
    }

    public boolean configDrift(Roster roster) {
        try {
            EngineInput input = assembler.assemble(
                    YearMonth.parse(roster.getRosterMonth()), roster.getSeed());
            return !ConfigHasher.hash(input).equals(roster.getConfigHash());
        } catch (RuntimeException e) {
            log.warn("Could not re-derive configuration for roster {}: {}",
                    roster.getId(), e.getMessage());
            return true;
        }
    }

    public RosterSummary toSummary(Roster roster) {
        return new RosterSummary(
                roster.getId(),
                roster.getRosterMonth(),
                roster.getVersion(),
                roster.getStatus(),
                roster.getScore(),
                roster.getGapLowerBound(),
                roster.getRowVersion(),
                roster.getGeneratedAt(),
                roster.getPublishedAt());
    }

    public EmployeeRow toEmployeeRow(Employee employee, MasterDataLookup.Snapshot snapshot) {
        Pod pod = snapshot.podById().get(employee.getPodId());
        return new EmployeeRow(
                employee.getId(),
                employee.getCode(),
                employee.getFullName(),
                employee.getPodId(),
                pod == null ? null : pod.getName(),
                employee.getRoleTitle(),
                employee.getStatus(),
                brandsFor(employee.getId(), snapshot));
    }

    /**
     * The brands an employee can currently serve, so the roster row answers "who is this
     * person and which client do they belong to?" without opening master data.
     */
    public String brandsFor(long employeeId, MasterDataLookup.Snapshot snapshot) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (Assignment assignment : snapshot.assignmentsByEmployee()
                .getOrDefault(employeeId, List.of())) {
            if (assignment.getEffectiveTo() != null
                    && assignment.getEffectiveTo().isBefore(LocalDate.now())) {
                continue;
            }
            BrandProcess bp = snapshot.brandProcessById().get(assignment.getBrandProcessId());
            Brand brand = bp == null ? null : snapshot.brandById().get(bp.getBrandId());
            if (brand != null) {
                names.add(brand.getName());
            }
        }
        return names.isEmpty() ? null : String.join(", ", names);
    }

    public BrandProcessRow toBrandProcessRow(BrandProcess bp, MasterDataLookup.Snapshot snapshot) {
        Brand brand = snapshot.brandById().get(bp.getBrandId());
        BusinessProcess process = snapshot.processById().get(bp.getProcessId());
        OperatingCalendar calendar = snapshot.calendarById().get(bp.getOperatingCalendarId());
        return new BrandProcessRow(
                bp.getId(),
                bp.getBrandId(),
                brand == null ? null : brand.getCode(),
                brand == null ? null : brand.getName(),
                bp.getProcessId(),
                process == null ? null : process.getCode(),
                process == null ? null : process.getName(),
                bp.getMinHeadcount(),
                bp.getPriority(),
                calendar == null ? null : calendar.getCode(),
                calendar == null ? null : calendar.getName(),
                bp.getActive());
    }

    /** Convenience for the CSV exporter and tests: a lookup keyed by employee and day. */
    public static Map<String, CellRow> indexCells(List<CellRow> cells) {
        Map<String, CellRow> index = new HashMap<>();
        for (CellRow cell : cells) {
            index.put(cell.employeeId() + "|" + cell.day(), cell);
        }
        return index;
    }

    /** Assignment lookup used by the UI to explain why a person can serve a process. */
    public static boolean assigned(Assignment assignment, LocalDate day) {
        return assignment.activeOn(day);
    }
}
