package in.datastraw.roster.service;

import in.datastraw.roster.domain.Roster;
import in.datastraw.roster.domain.RosterDay;
import in.datastraw.roster.engine.DemandGrid;
import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RestRules;
import in.datastraw.roster.repository.RosterDayRepository;
import in.datastraw.roster.repository.RosterRepository;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns holiday and (policy permitting) weekly-off work into comp-off credits.
 *
 * Accrual happens on publish, not on generation: a draft can still be thrown away, and
 * an employee should not earn time off for a plan that never took effect. The insert is
 * idempotent through the (employee, earned_on, source_roster) unique key, so publishing,
 * re-publishing after a repair, or a retried request cannot double-credit the same day.
 *
 * A credit carries its source roster and day, an expiry, and the note explaining which
 * rule earned it, so a later balance is always traceable.
 */
@Service
public class CompOffService {

    private final RosterRepository rosters;
    private final RosterDayRepository rosterDays;
    private final EngineInputAssembler assembler;
    private final JdbcTemplate jdbc;

    public CompOffService(RosterRepository rosters, RosterDayRepository rosterDays,
            EngineInputAssembler assembler, JdbcTemplate jdbc) {
        this.rosters = rosters;
        this.rosterDays = rosterDays;
        this.assembler = assembler;
        this.jdbc = jdbc;
    }

    @Transactional
    public int accrueOnPublish(long rosterId) {
        Roster roster = rosters.findById(rosterId).orElse(null);
        if (roster == null) {
            return 0;
        }
        List<Map<String, Object>> policies = jdbc.queryForList("""
                select earns_on_weekly_off, earns_on_public_holiday, expiry_days
                from comp_off_policy
                where active = true
                order by id
                limit 1
                """);
        if (policies.isEmpty()) {
            return 0;
        }
        Map<String, Object> policy = policies.get(0);
        boolean earnsWeeklyOff = Boolean.TRUE.equals(policy.get("earns_on_weekly_off"));
        boolean earnsHoliday = Boolean.TRUE.equals(policy.get("earns_on_public_holiday"));
        int expiryDays = ((Number) policy.get("expiry_days")).intValue();
        if (!earnsWeeklyOff && !earnsHoliday) {
            return 0;
        }

        YearMonth month = YearMonth.parse(roster.getRosterMonth());
        EngineInput input = assembler.assemble(month, roster.getSeed());
        DemandGrid grid = new DemandGrid(input);
        Map<Long, EngineInput.EmployeeDef> employees = new HashMap<>();
        for (EngineInput.EmployeeDef employee : input.employees()) {
            employees.put(employee.id(), employee);
        }

        List<RosterDay> rows = rosterDays.findByRosterIdOrderByEmployeeIdAscDayAsc(rosterId);
        Map<String, Integer> offsPerWeek = new HashMap<>();
        for (RosterDay row : rows) {
            if ("WEEKLY_OFF".equals(row.getStatus())) {
                offsPerWeek.merge(row.getEmployeeId() + "|" + RestRules.isoWeekKey(row.getDay()),
                        1, Integer::sum);
            }
        }

        int credited = 0;
        for (RosterDay row : rows) {
            if (!"WORKING".equals(row.getStatus())) {
                continue;
            }
            EngineInput.EmployeeDef employee = employees.get(row.getEmployeeId());
            if (employee == null) {
                continue;
            }
            LocalDate day = row.getDay();
            String note;
            if (earnsHoliday && grid.isHolidayForEmployee(employee.id(), day)) {
                note = "Worked on a public holiday";
            } else if (earnsWeeklyOff
                    && employee.preferredOffDays().contains(day.getDayOfWeek())
                    && offsPerWeek.getOrDefault(
                            employee.id() + "|" + RestRules.isoWeekKey(day), 0)
                            < employee.offsPerWeek()) {
                note = "Worked on a weekly off";
            } else {
                continue;
            }
            int inserted = jdbc.update("""
                    insert ignore into comp_off_ledger
                        (employee_id, earned_on, source_roster_id, status, expires_on, note)
                    values (?, ?, ?, 'EARNED', ?, ?)
                    """, employee.id(), Date.valueOf(day), rosterId,
                    Date.valueOf(day.plusDays(expiryDays)), note);
            credited += inserted;
        }
        return credited;
    }

    /** Marks credits whose expiry has passed. Safe to call on any read. */
    @Transactional
    public int expire(LocalDate today) {
        return jdbc.update("""
                update comp_off_ledger
                set status = 'EXPIRED'
                where status = 'EARNED' and expires_on is not null and expires_on < ?
                """, Date.valueOf(today));
    }
}
