package in.datastraw.roster;

import static org.assertj.core.api.Assertions.assertThat;

import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterCoverage;
import in.datastraw.roster.engine.DayStatus;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterGenerator;
import in.datastraw.roster.engine.RosterPlan;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.RosterCoverageRepository;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.service.ConfigHasher;
import in.datastraw.roster.service.EngineInputAssembler;
import in.datastraw.roster.service.RosterPipelineService;
import in.datastraw.roster.service.RosterPipelineService.PipelineResult;
import in.datastraw.roster.service.RosterPersistenceService.PersistedRoster;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The test that makes the whole build defensible: the engine is run against the real
 * 34-employee seed on MySQL 8.4, not against a hand-built fixture.
 *
 * It asserts three independent things:
 *
 *   - the assembler applies the business rules (32 rostered, bench and unallocated
 *     people excluded, PENDING leave ignored, APPROVED leave honoured);
 *   - the persisted rows match the plan exactly, including the coverage deficit;
 *   - the same seed reproduces the same roster.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RosterPipelineIT {

    private static final YearMonth MARCH_2026 = YearMonth.of(2026, 3);
    private static final YearMonth FEBRUARY_2026 = YearMonth.of(2026, 2);
    private static final long SEED = 20260301L;

    private static final int ROSTERED_EMPLOYEES = 32;
    private static final int BRAND_PROCESSES = 61;
    private static final int DAYS_IN_MARCH = 31;
    private static final int MARCH_ROSTER_DAYS = ROSTERED_EMPLOYEES * DAYS_IN_MARCH;

    @Autowired
    private EngineInputAssembler assembler;

    @Autowired
    private RosterPipelineService pipeline;

    @Autowired
    private RosterRepository rosters;

    @Autowired
    private RosterDayRepository rosterDays;

    @Autowired
    private RosterCoverageRepository coverage;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theRealDatasetAssemblesToThirtyTwoRosteredEmployeesAndSixtyOneProcesses() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);

        assertThat(input.employees()).hasSize(ROSTERED_EMPLOYEES);
        assertThat(input.brandProcesses()).hasSize(BRAND_PROCESSES);
        assertThat(input.assignments()).hasSize(62);
        assertThat(input.employees())
                .as("Farhan Qureshi has no assignment and Kabir Anand is on the bench")
                .extracting(EngineInput.EmployeeDef::id)
                .doesNotContain(6L, 34L);
        assertThat(input.leaves())
                .as("there is no APPROVED leave inside March 2026")
                .isEmpty();
    }

    @Test
    void unallocatedActiveEmployeesAreReportedInsteadOfRosteredAsWeeklyOff() {
        List<Employee> unallocated = assembler.unallocated(MARCH_2026);

        assertThat(unallocated)
                .extracting(Employee::getFullName)
                .containsExactly("Farhan Qureshi");
    }

    @Test
    void pendingLeaveDoesNotReduceCapacity() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);
        RosterPlan plan = new RosterGenerator().generate(input);

        LocalDate from = LocalDate.of(2026, 3, 20);
        LocalDate to = LocalDate.of(2026, 3, 21);

        assertThat(input.leaves())
                .as("Ishita Roy's 20-21 March request is still PENDING")
                .noneMatch(l -> l.employeeId() == 13);
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 13
                        && !c.day().isBefore(from) && !c.day().isAfter(to))
                .noneMatch(c -> c.status() == DayStatus.LEAVE);
    }

    @Test
    void approvedLeaveIsHonouredOnTheRealDataset() {
        EngineInput input = assembler.assemble(FEBRUARY_2026, SEED);
        RosterPlan plan = new RosterGenerator().generate(input);

        LocalDate from = LocalDate.of(2026, 2, 10);
        LocalDate to = LocalDate.of(2026, 2, 12);

        assertThat(input.leaves())
                .as("Kavya Pillai's February leave is APPROVED")
                .anyMatch(l -> l.employeeId() == 23
                        && l.from().equals(from) && l.to().equals(to));
        assertThat(plan.cells())
                .filteredOn(c -> c.employeeId() == 23
                        && !c.day().isBefore(from) && !c.day().isAfter(to))
                .allMatch(c -> c.status() == DayStatus.LEAVE);
    }

    @Test
    void thePipelinePersistsOneRowPerEmployeePerDayAndCoverageMatchesTheScore() {
        PipelineResult result = pipeline.generateAndPersist(MARCH_2026, SEED);
        PersistedRoster persisted = result.persisted();
        long rosterId = persisted.rosterId();

        assertThat(persisted.dayRows()).isEqualTo(MARCH_ROSTER_DAYS);
        assertThat(rosterDays.countByRosterId(rosterId)).isEqualTo(MARCH_ROSTER_DAYS);
        assertThat(persisted.coverageRows())
                .as("61 brand-processes x 31 days, minus closed days and holidays")
                .isEqualTo(1690);
        assertThat(coverage.countByRosterId(rosterId)).isEqualTo(1690);

        List<RosterCoverage> rows = coverage.findByRosterIdOrderByDayAscBrandProcessIdAsc(rosterId);
        int deficit = rows.stream().mapToInt(RosterCoverage::deficit).sum();
        assertThat(deficit)
                .as("sum of required minus covered must equal the engine's uncovered score")
                .isEqualTo(result.plan().score().uncovered());
        assertThat(result.plan().score().uncovered())
                .as("the real dataset has genuine gaps, not a perfect roster")
                .isPositive();
        assertThat(result.plan().feasibility().gapLowerBound())
                .as("the feasibility gap is a floor, so it can never exceed what is actually uncovered")
                .isLessThanOrEqualTo(result.plan().score().uncovered());
        assertThat(persisted.uncoveredPersonDays()).isEqualTo(deficit);

        assertThat(rosterDays.countByRosterIdAndStatus(rosterId, "WORKING"))
                .isEqualTo(result.plan().daysWith(DayStatus.WORKING));
        assertThat(rosterDays.countByRosterIdAndStatus(rosterId, "WEEKLY_OFF"))
                .isEqualTo(result.plan().daysWith(DayStatus.WEEKLY_OFF));
        assertThat(rosterDays.countByRosterIdAndStatus(rosterId, "LEAVE"))
                .isZero();

        Integer invariantViolations = jdbc.queryForObject("""
                select count(*) from roster_day
                where roster_id = ?
                  and ((status = 'WORKING' and brand_id is null)
                    or (status <> 'WORKING' and brand_id is not null))
                """, Integer.class, rosterId);
        assertThat(invariantViolations).isZero();

        Roster roster = rosters.findById(rosterId).orElseThrow();
        assertThat(roster.getRosterMonth()).isEqualTo("2026-03");
        assertThat(roster.getVersion()).isEqualTo(1);
        assertThat(roster.getStatus()).isEqualTo("DRAFT");
        assertThat(roster.getScore()).isEqualTo(result.plan().score().total());
        assertThat(roster.getGapLowerBound())
                .isEqualTo(result.plan().feasibility().gapLowerBound());
        assertThat(roster.getConfigHash()).hasSize(64);
        assertThat(roster.getSeed()).isEqualTo(SEED);
    }

    @Test
    void theSameSeedProducesTheSameRoster() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);

        RosterPlan first = new RosterGenerator().generate(input);
        RosterPlan second = new RosterGenerator().generate(input);

        assertThat(second.cells()).isEqualTo(first.cells());
        assertThat(second.score()).isEqualTo(first.score());
    }

    @Test
    void manishOverAllocationSurfacesAsStructuralWarnings() {
        EngineInput input = assembler.assemble(MARCH_2026, SEED);

        int allocation = input.assignments().stream()
                .filter(a -> a.employeeId() == 24)
                .mapToInt(EngineInput.AssignmentDef::allocationPct)
                .sum();
        assertThat(allocation)
                .as("Manish Tiwari is seeded at 100% + 20%")
                .isEqualTo(120);

        RosterPlan plan = new RosterGenerator().generate(input);
        assertThat(plan.feasibility().warnings())
                .as("a 20% share cannot cover a one-person weekday process")
                .anyMatch(w -> w.contains("Brand-process 42"));
        assertThat(plan.feasibility().warnings())
                .as("a 100% share is still below 7/6 FTE for a 365-day process")
                .anyMatch(w -> w.contains("Brand-process 39"));
    }

    @Test
    void theConfigHashIsStableAndSensitiveToTheMonth() {
        String march = ConfigHasher.hash(assembler.assemble(MARCH_2026, SEED));
        String marchAgain = ConfigHasher.hash(assembler.assemble(MARCH_2026, SEED));
        String february = ConfigHasher.hash(assembler.assemble(FEBRUARY_2026, SEED));

        assertThat(marchAgain).isEqualTo(march).hasSize(64);
        assertThat(february).isNotEqualTo(march);
    }
}
