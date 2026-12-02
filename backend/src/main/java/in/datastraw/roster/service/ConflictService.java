package in.datastraw.roster.service;

import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.validation.Conflict;
import in.datastraw.roster.validation.RosterValidator;
import in.datastraw.roster.web.dto.RosterDtos.ConflictDto;
import in.datastraw.roster.web.dto.RosterDtos.ConflictReport;
import in.datastraw.roster.web.dto.RosterDtos.ConflictSummary;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Re-runs the conflict rules against a persisted roster.
 *
 * Nothing is stored: the report is derived from roster_day plus the current master
 * data. That is what makes configuration drift visible instead of silently validating
 * a plan against the rules it was generated with.
 */
@Service
public class ConflictService {

    private final RosterQueryService rosterQuery;
    private final RosterDayRepository rosterDays;
    private final MasterDataLookup lookup;
    private final CurrentUserService currentUsers;
    private final EngineInputAssembler assembler;

    public ConflictService(RosterQueryService rosterQuery, RosterDayRepository rosterDays,
            MasterDataLookup lookup, CurrentUserService currentUsers,
            EngineInputAssembler assembler) {
        this.rosterQuery = rosterQuery;
        this.rosterDays = rosterDays;
        this.lookup = lookup;
        this.currentUsers = currentUsers;
        this.assembler = assembler;
    }

    @Transactional(readOnly = true)
    public ConflictReport report(YearMonth month, Integer version) {
        CurrentUser user = currentUsers.require();
        Roster roster = rosterQuery.resolve(month, version);
        MasterDataLookup.Snapshot snapshot = lookup.load(user);

        EngineInput input = assembler.assemble(month, roster.getSeed());
        DemandGrid grid = new DemandGrid(input);
        List<RosterPlan.Cell> cells = rosterDays
                .findByRosterIdOrderByEmployeeIdAscDayAsc(roster.getId()).stream()
                .map(ConflictService::toCell)
                .toList();

        List<Conflict> detected = new RosterValidator(input, grid).validate(cells);
        List<ConflictDto> visible = new ArrayList<>();
        for (Conflict conflict : detected) {
            if (isVisible(conflict, user, snapshot)) {
                visible.add(toDto(conflict, snapshot));
            }
        }
        visible.sort(Comparator
                .comparingInt((ConflictDto c) -> severityRank(c.severity())).reversed()
                .thenComparing(ConflictDto::day, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ConflictDto::type));

        return new ConflictReport(
                roster.getId(),
                roster.getRosterMonth(),
                roster.getVersion(),
                rosterQuery.configDrift(roster),
                summarise(visible),
                List.copyOf(visible));
    }

    private static boolean isVisible(Conflict conflict, CurrentUser user,
            MasterDataLookup.Snapshot snapshot) {
        if (user.isAdmin()) {
            return true;
        }
        if (user.isEmployee()) {
            return conflict.employeeId() != null
                    && conflict.employeeId().equals(user.employeeId());
        }
        boolean employeeVisible = conflict.employeeId() != null
                && snapshot.visibleEmployeeIds().contains(conflict.employeeId());
        boolean brandProcessVisible = conflict.brandProcessId() != null
                && snapshot.visibleBrandProcessIds().contains(conflict.brandProcessId());
        return employeeVisible || brandProcessVisible;
    }

    private static ConflictDto toDto(Conflict conflict, MasterDataLookup.Snapshot snapshot) {
        return new ConflictDto(
                conflict.type().name(),
                conflict.severity().name(),
                conflict.day(),
                conflict.employeeId(),
                snapshot.employeeName(conflict.employeeId()),
                conflict.brandProcessId(),
                conflict.brandProcessId() == null
                        ? null
                        : snapshot.brandProcessLabel().getOrDefault(
                                conflict.brandProcessId(),
                                "Brand-process " + conflict.brandProcessId()),
                conflict.count(),
                conflict.message(),
                conflict.suggestion(),
                conflict.isBlocker());
    }

    private static ConflictSummary summarise(List<ConflictDto> conflicts) {
        int blockers = 0;
        int high = 0;
        int medium = 0;
        int low = 0;
        for (ConflictDto conflict : conflicts) {
            switch (conflict.severity()) {
                case "BLOCKER" -> blockers++;
                case "HIGH" -> high++;
                case "MEDIUM" -> medium++;
                default -> low++;
            }
        }
        return new ConflictSummary(conflicts.size(), blockers, high, medium, low);
    }

    private static int severityRank(String severity) {
        return switch (severity) {
            case "BLOCKER" -> 3;
            case "HIGH" -> 2;
            case "MEDIUM" -> 1;
            default -> 0;
        };
    }

    private static RosterPlan.Cell toCell(RosterDay day) {
        return new RosterPlan.Cell(
                day.getEmployeeId(),
                day.getDay(),
                day.getBrandProcessId(),
                toStatus(day.getStatus()),
                Boolean.TRUE.equals(day.getRelief()));
    }

    private static DayStatus toStatus(String status) {
        if (status == null) {
            return DayStatus.CORRUPT;
        }
        return switch (status) {
            case "WORKING" -> DayStatus.WORKING;
            case "WEEKLY_OFF" -> DayStatus.WEEKLY_OFF;
            case "LEAVE" -> DayStatus.LEAVE;
            case "UNAVAILABLE" -> DayStatus.UNAVAILABLE;
            case "PUBLIC_HOLIDAY" -> DayStatus.PUBLIC_HOLIDAY;
            case "COMP_OFF" -> DayStatus.COMP_OFF;
            case "CLOSED", "NOT_SCHEDULED" -> DayStatus.CLOSED;
            case "IDLE_AVAILABLE" -> DayStatus.IDLE_AVAILABLE;
            default -> DayStatus.CORRUPT;
        };
    }
}
