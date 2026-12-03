package in.datastraw.roster.service;

import in.datastraw.roster.domain.Assignment;
import in.datastraw.roster.domain.Brand;
import in.datastraw.roster.domain.BrandProcess;
import in.datastraw.roster.domain.BusinessProcess;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.OperatingCalendar;
import in.datastraw.roster.domain.Pod;
import in.datastraw.roster.domain.PublicHoliday;
import in.datastraw.roster.domain.WeeklyOffPolicy;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.web.dto.MasterDataDtos.AssignmentRow;
import in.datastraw.roster.web.dto.MasterDataDtos.BrandRow;
import in.datastraw.roster.web.dto.MasterDataDtos.CalendarRow;
import in.datastraw.roster.web.dto.MasterDataDtos.HolidayRow;
import in.datastraw.roster.web.dto.MasterDataDtos.MasterData;
import in.datastraw.roster.web.dto.MasterDataDtos.PodRow;
import in.datastraw.roster.web.dto.MasterDataDtos.ProcessRow;
import in.datastraw.roster.web.dto.MasterDataDtos.WeeklyOffRow;
import in.datastraw.roster.web.dto.RosterDtos.BrandProcessRow;
import in.datastraw.roster.web.dto.RosterDtos.EmployeeRow;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MasterDataQueryService {

    private final MasterDataLookup lookup;
    private final CurrentUserService currentUsers;

    public MasterDataQueryService(MasterDataLookup lookup, CurrentUserService currentUsers) {
        this.lookup = lookup;
        this.currentUsers = currentUsers;
    }

    @Transactional(readOnly = true)
    public MasterData get() {
        CurrentUser user = currentUsers.require();
        MasterDataLookup.Snapshot snapshot = lookup.load(user);

        List<PodRow> pods = snapshot.pods().stream()
                .sorted(Comparator.comparing(Pod::getId))
                .map(pod -> new PodRow(pod.getId(), pod.getName(), pod.getDescription(),
                        pod.getLeadEmployeeId()))
                .toList();

        List<BrandRow> brands = snapshot.brands().stream()
                .sorted(Comparator.comparing(Brand::getId))
                .map(brand -> new BrandRow(brand.getId(), brand.getCode(), brand.getName(),
                        brand.getOwningPodId(), brand.getTimezone(), brand.getStatus()))
                .toList();

        List<ProcessRow> processes = snapshot.processes().stream()
                .sorted(Comparator.comparing(BusinessProcess::getId))
                .map(process -> new ProcessRow(process.getId(), process.getCode(),
                        process.getName(), process.getDescription()))
                .toList();

        List<BrandProcessRow> brandProcesses = snapshot.brandProcesses().stream()
                .sorted(Comparator.comparing(BrandProcess::getId))
                .map(bp -> toBrandProcessRow(bp, snapshot))
                .toList();

        List<EmployeeRow> employees = snapshot.visibleEmployeesSorted().stream()
                .map(employee -> toEmployeeRow(employee, snapshot, user.isAdmin()))
                .toList();

        List<AssignmentRow> assignments = snapshot.assignments().stream()
                .sorted(Comparator.comparing(Assignment::getEmployeeId)
                        .thenComparing(Assignment::getBrandProcessId))
                .map(assignment -> new AssignmentRow(
                        assignment.getId(),
                        assignment.getEmployeeId(),
                        assignment.getBrandProcessId(),
                        assignment.getAllocationPct(),
                        assignment.getPrimary(),
                        assignment.getEffectiveFrom(),
                        assignment.getEffectiveTo()))
                .toList();

        List<CalendarRow> calendars = snapshot.calendars().stream()
                .sorted(Comparator.comparing(OperatingCalendar::getId))
                .map(calendar -> new CalendarRow(calendar.getId(), calendar.getCode(),
                        calendar.getName(), calendar.getWeekdayMask(),
                        calendar.getWorksOnPublicHoliday()))
                .toList();

        List<WeeklyOffRow> policies = snapshot.weeklyOffPolicies().stream()
                .sorted(Comparator.comparing(WeeklyOffPolicy::getEmployeeId))
                .map(policy -> new WeeklyOffRow(policy.getEmployeeId(), policy.getRule(),
                        policy.getOffsPerWeek(), policy.getPreferredDays(), policy.getFlexible()))
                .toList();

        List<HolidayRow> holidays = snapshot.holidays().stream()
                .sorted(Comparator.comparing(PublicHoliday::getDay)
                        .thenComparing(PublicHoliday::getId))
                .map(holiday -> new HolidayRow(holiday.getId(), holiday.getDay(),
                        holiday.getName(), holiday.getFestivalGroup(),
                        holiday.getHolidayType(), holiday.getBrandId()))
                .toList();

        return new MasterData(pods, brands, processes, brandProcesses, employees, assignments,
                calendars, policies, holidays);
    }

    private static EmployeeRow toEmployeeRow(Employee employee, MasterDataLookup.Snapshot snapshot,
            boolean includeContact) {
        Pod pod = snapshot.podById().get(employee.getPodId());
        return new EmployeeRow(employee.getId(), employee.getCode(), employee.getFullName(),
                employee.getPodId(), pod == null ? null : pod.getName(),
                employee.getRoleTitle(), employee.getStatus(),
                brandsFor(employee.getId(), snapshot),
                includeContact ? employee.getEmail() : null,
                includeContact ? employee.getEmploymentType() : null,
                includeContact ? employee.getJoinedOn() : null);
    }

    private static String brandsFor(long employeeId, MasterDataLookup.Snapshot snapshot) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (Assignment assignment : snapshot.assignmentsByEmployee()
                .getOrDefault(employeeId, List.of())) {
            BrandProcess bp = snapshot.brandProcessById().get(assignment.getBrandProcessId());
            Brand brand = bp == null ? null : snapshot.brandById().get(bp.getBrandId());
            if (brand != null) {
                names.add(brand.getName());
            }
        }
        return names.isEmpty() ? null : String.join(", ", names);
    }

    private static BrandProcessRow toBrandProcessRow(BrandProcess bp,
            MasterDataLookup.Snapshot snapshot) {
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
}
