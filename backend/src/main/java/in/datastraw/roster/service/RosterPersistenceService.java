package in.datastraw.roster.service;

import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.engine.CoverageCounter;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.repository.RosterRepository;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes one generated plan as a new roster version.
 *
 * The header goes through JPA so the version and hash are managed in one place. The
 * two child tables use a JDBC batch instead: roster_day is ~1,000 rows and
 * roster_coverage is ~1,900, and a per-row merge would issue a SELECT before every
 * INSERT. A batch keeps generation interactive.
 *
 * Nothing is updated in place. A rerun creates version n+1, which is what lets a
 * manager compare March v1 with March v2 after a leave approval.
 */
@Service
public class RosterPersistenceService {

    private static final String DAY_SQL = """
            INSERT INTO roster_day
                (roster_id, employee_id, day, status, brand_id, brand_process_id, is_manual,
                 note, is_relief, relief_reason, is_locked)
            VALUES (?, ?, ?, ?, ?, ?, FALSE, NULL, ?, ?, FALSE)
            """;

    private static final String COVERAGE_SQL = """
            INSERT INTO roster_coverage (roster_id, brand_process_id, day, required_headcount, covered)
            VALUES (?, ?, ?, ?, ?)
            """;

    private final RosterRepository rosters;
    private final JdbcTemplate jdbc;

    public RosterPersistenceService(RosterRepository rosters, JdbcTemplate jdbc) {
        this.rosters = rosters;
        this.jdbc = jdbc;
    }

    public PersistedRoster persist(EngineInput input, RosterPlan plan) {
        return persist(input, plan, null);
    }

    /**
     * Persists a plan, optionally recording the version it repairs. A repair writes a new
     * draft like any regeneration; repair_of_id is what lets the diff view say which
     * version the manager actually started from.
     */
    @Transactional
    public PersistedRoster persist(EngineInput input, RosterPlan plan, Long repairOfId) {
        String month = plan.month().toString();
        int version = rosters.maxVersion(month) + 1;
        String configHash = ConfigHasher.hash(input);

        Roster roster = rosters.save(new Roster(
                month,
                version,
                configHash,
                input.seed(),
                1,
                plan.score().total(),
                plan.feasibility().gapLowerBound()));
        long rosterId = roster.getId();

        if (repairOfId != null) {
            jdbc.update("update roster set repair_of_id = ? where id = ?", repairOfId, rosterId);
        }

        Map<Long, Long> brandByBrandProcess = new HashMap<>();
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            brandByBrandProcess.put(bp.id(), bp.brandId());
        }

        List<Object[]> dayRows = new ArrayList<>(plan.cells().size());
        DemandGrid grid = new DemandGrid(input);
        Map<Long, Map<LocalDate, Integer>> covered = CoverageCounter.count(input, grid, plan.cells());
        for (RosterPlan.Cell cell : plan.cells()) {
            Long brandId = null;
            Long brandProcessId = null;
            if (cell.status() == DayStatus.WORKING) {
                brandId = brandByBrandProcess.get(cell.brandProcessId());
                if (brandId == null) {
                    throw new IllegalStateException(
                            "Plan contains brand-process " + cell.brandProcessId()
                                    + " which is not in the engine input");
                }
                brandProcessId = cell.brandProcessId();
            }
            dayRows.add(new Object[] {
                    rosterId,
                    cell.employeeId(),
                    Date.valueOf(cell.day()),
                    cell.status().name(),
                    brandId,
                    brandProcessId,
                    cell.relief(),
                    cell.relief() ? "Qualified relief cover" : null
            });
        }
        jdbc.batchUpdate(DAY_SQL, dayRows);

        List<Object[]> coverageRows = new ArrayList<>();
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            Map<LocalDate, Integer> perDay = covered.getOrDefault(bp.id(), Map.of());
            for (LocalDate day : grid.days()) {
                int required = grid.required(bp.id(), day);
                if (required == 0) {
                    continue;
                }
                coverageRows.add(new Object[] {
                        rosterId,
                        bp.id(),
                        Date.valueOf(day),
                        required,
                        perDay.getOrDefault(day, 0)
                });
            }
        }
        jdbc.batchUpdate(COVERAGE_SQL, coverageRows);

        return new PersistedRoster(rosterId, version, dayRows.size(), coverageRows.size(),
                plan.score().uncovered());
    }

    public record PersistedRoster(
            long rosterId,
            int version,
            int dayRows,
            int coverageRows,
            int uncoveredPersonDays) {
    }
}
