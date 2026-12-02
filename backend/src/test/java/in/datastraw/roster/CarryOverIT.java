package in.datastraw.roster;

import static org.assertj.core.api.Assertions.assertThat;

import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterGenerator;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.service.EngineInputAssembler;
import in.datastraw.roster.service.RosterPipelineService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The rest rule must survive a month boundary: an employee who worked the last days of
 * one month may not be given a seventh consecutive day on the first of the next.
 *
 * November and December are used because no other integration test touches them; the
 * rosters created here are removed afterwards so the shared database is left as found.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CarryOverIT {

    private static final YearMonth NOVEMBER_2026 = YearMonth.of(2026, 11);
    private static final YearMonth DECEMBER_2026 = YearMonth.of(2026, 12);
    private static final long SEED = 20261201L;

    @Autowired
    private EngineInputAssembler assembler;

    @Autowired
    private RosterPipelineService pipeline;

    @Autowired
    private RosterRepository rosters;

    @Autowired
    private RosterDayRepository rosterDays;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void removeTestRosters() {
        deleteRosterMonth(NOVEMBER_2026);
        deleteRosterMonth(DECEMBER_2026);
    }

    @Test
    void theFirstMonthOfTheSequenceStartsWithNoCarry() {
        assertThat(assembler.assemble(DECEMBER_2026, SEED).trailingWorkingRun()).isEmpty();
    }

    @Test
    void theAssemblerReadsTheTrailingRunFromThePreviousMonth() {
        pipeline.generateAndPersist(NOVEMBER_2026, SEED);
        Roster november = latest(NOVEMBER_2026);

        EngineInput december = assembler.assemble(DECEMBER_2026, SEED);

        assertThat(december.trailingWorkingRun()).isEqualTo(trailingRuns(november));
        assertThat(december.trailingWorkingRun().values())
                .allMatch(run -> run >= 1 && run <= EngineInput.MAX_CONSECUTIVE_DAYS);
    }

    @Test
    void aSixDayRunAtMonthEndForcesTheFirstDayOfTheNextMonthOff() {
        pipeline.generateAndPersist(NOVEMBER_2026, SEED);
        Roster november = latest(NOVEMBER_2026);
        RosterDay reference = rosterDays
                .findByRosterIdOrderByEmployeeIdAscDayAsc(november.getId()).stream()
                .filter(day -> "WORKING".equals(day.getStatus()))
                .findFirst()
                .orElseThrow();
        long employeeId = reference.getEmployeeId();

        LocalDate forcedFrom = LocalDate.of(2026, 11, 25);
        for (LocalDate day = forcedFrom; !day.isAfter(NOVEMBER_2026.atEndOfMonth());
                day = day.plusDays(1)) {
            jdbc.update("""
                    update roster_day
                    set status = 'WORKING', brand_id = ?, brand_process_id = ?
                    where roster_id = ? and employee_id = ? and day = ?
                    """, reference.getBrandId(), reference.getBrandProcessId(),
                    november.getId(), employeeId, day);
        }

        EngineInput december = assembler.assemble(DECEMBER_2026, SEED);
        assertThat(december.carryFor(employeeId)).isEqualTo(6);

        RosterPlan plan = new RosterGenerator().generate(december);
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == employeeId
                        && c.day().equals(LocalDate.of(2026, 12, 1)))
                .singleElement()
                .satisfies(c -> assertThat(c.status()).isNotEqualTo(DayStatus.WORKING));
        assertThat(plan.score().consecutive())
                .as("no employee may work seven days across the boundary")
                .isZero();
        assertThat(plan.score().restGap()).isZero();
    }

    // --------------------------------------------------------------- helpers

    private Roster latest(YearMonth month) {
        return rosters.findByRosterMonthOrderByVersionDesc(month.toString()).get(0);
    }

    private Map<Long, Integer> trailingRuns(Roster roster) {
        Map<Long, Map<LocalDate, String>> statusByEmployee = new HashMap<>();
        for (RosterDay day : rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(roster.getId())) {
            statusByEmployee.computeIfAbsent(day.getEmployeeId(), key -> new HashMap<>())
                    .put(day.getDay(), day.getStatus());
        }
        YearMonth month = YearMonth.parse(roster.getRosterMonth());
        Map<Long, Integer> runs = new HashMap<>();
        for (Map.Entry<Long, Map<LocalDate, String>> entry : statusByEmployee.entrySet()) {
            int run = 0;
            for (LocalDate day = month.atEndOfMonth();
                    run < EngineInput.MAX_CONSECUTIVE_DAYS
                            && "WORKING".equals(entry.getValue().get(day));
                    day = day.minusDays(1)) {
                run++;
            }
            if (run > 0) {
                runs.put(entry.getKey(), run);
            }
        }
        return runs;
    }

    private void deleteRosterMonth(YearMonth month) {
        for (Roster roster : rosters.findByRosterMonthOrderByVersionDesc(month.toString())) {
            jdbc.update("delete from roster where id = ?", roster.getId());
        }
    }
}
