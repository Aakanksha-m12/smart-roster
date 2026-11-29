package in.datastraw.roster.service;

import in.datastraw.roster.domain.Assignment;
import in.datastraw.roster.domain.Brand;
import in.datastraw.roster.domain.BrandProcess;
import in.datastraw.roster.domain.BusinessProcess;
import in.datastraw.roster.domain.CoverageOverride;
import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.domain.OperatingCalendar;
import in.datastraw.roster.domain.Pod;
import in.datastraw.roster.domain.PublicHoliday;
import in.datastraw.roster.domain.WeeklyOffPolicy;
import in.datastraw.roster.repository.AssignmentRepository;
import in.datastraw.roster.repository.BrandProcessRepository;
import in.datastraw.roster.repository.BrandRepository;
import in.datastraw.roster.repository.BusinessProcessRepository;
import in.datastraw.roster.repository.CoverageOverrideRepository;
import in.datastraw.roster.repository.EmployeeRepository;
import in.datastraw.roster.repository.OperatingCalendarRepository;
import in.datastraw.roster.repository.PodRepository;
import in.datastraw.roster.repository.PublicHolidayRepository;
import in.datastraw.roster.repository.WeeklyOffPolicyRepository;
import in.datastraw.roster.security.CurrentUser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads the master data once per request and derives what the caller may see.
 *
 * Every read endpoint uses this snapshot rather than querying tables ad hoc. That keeps
 * one definition of "visible employee" and "visible brand-process", which is the only
 * reliable way to avoid an IDOR hole appearing in one endpoint and not another.
 */
@Service
public class MasterDataLookup {

    private final EmployeeRepository employees;
    private final PodRepository pods;
    private final BrandRepository brands;
    private final BusinessProcessRepository processes;
    private final BrandProcessRepository brandProcesses;
    private final OperatingCalendarRepository calendars;
    private final AssignmentRepository assignments;
    private final WeeklyOffPolicyRepository weeklyOffPolicies;
    private final PublicHolidayRepository holidays;
    private final CoverageOverrideRepository overrides;

    public MasterDataLookup(EmployeeRepository employees, PodRepository pods,
            BrandRepository brands, BusinessProcessRepository processes,
            BrandProcessRepository brandProcesses, OperatingCalendarRepository calendars,
            AssignmentRepository assignments, WeeklyOffPolicyRepository weeklyOffPolicies,
            PublicHolidayRepository holidays, CoverageOverrideRepository overrides) {
        this.employees = employees;
        this.pods = pods;
        this.brands = brands;
        this.processes = processes;
        this.brandProcesses = brandProcesses;
        this.calendars = calendars;
        this.assignments = assignments;
        this.weeklyOffPolicies = weeklyOffPolicies;
        this.holidays = holidays;
        this.overrides = overrides;
    }

    @Transactional(readOnly = true)
    public Snapshot load(CurrentUser user) {
        List<Employee> allEmployees = employees.findAllByOrderByIdAsc();
        List<Pod> allPods = pods.findAllByOrderByIdAsc();
        List<Brand> allBrands = brands.findAllByOrderByIdAsc();
        List<BusinessProcess> allProcesses = processes.findAllByOrderByIdAsc();
        List<BrandProcess> allBrandProcesses = brandProcesses.findAllByOrderByIdAsc();
        List<OperatingCalendar> allCalendars = calendars.findAllByOrderByIdAsc();
        List<Assignment> allAssignments = assignments.findAllByOrderByEmployeeIdAscBrandProcessIdAsc();
        List<WeeklyOffPolicy> allPolicies = weeklyOffPolicies.findAll();
        List<PublicHoliday> allHolidays = holidays.findAll();
        List<CoverageOverride> allOverrides = overrides.findAll();

        Set<Long> visibleEmployeeIds = visibleEmployeeIds(user, allEmployees);
        Set<Long> assignedBrandProcessIds = allAssignments.stream()
                .filter(a -> visibleEmployeeIds.contains(a.getEmployeeId()))
                .map(Assignment::getBrandProcessId)
                .collect(Collectors.toSet());
        Set<Long> ownedBrandIds = allBrands.stream()
                .filter(brand -> user.isPodLead()
                        && user.podId() != null
                        && Objects.equals(brand.getOwningPodId(), user.podId()))
                .map(Brand::getId)
                .collect(Collectors.toSet());

        Set<Long> visibleBrandProcessIds = new HashSet<>();
        if (user.isAdmin()) {
            allBrandProcesses.forEach(bp -> visibleBrandProcessIds.add(bp.getId()));
        } else {
            for (BrandProcess bp : allBrandProcesses) {
                if (assignedBrandProcessIds.contains(bp.getId())
                        || ownedBrandIds.contains(bp.getBrandId())) {
                    visibleBrandProcessIds.add(bp.getId());
                }
            }
        }

        Set<Long> visibleBrandIds = allBrandProcesses.stream()
                .filter(bp -> visibleBrandProcessIds.contains(bp.getId()))
                .map(BrandProcess::getBrandId)
                .collect(Collectors.toCollection(HashSet::new));
        visibleBrandIds.addAll(ownedBrandIds);

        Set<Long> visiblePodIds = allPods.stream()
                .filter(pod -> user.isAdmin()
                        || (user.isPodLead() && Objects.equals(user.podId(), pod.getId()))
                        || (user.isEmployee() && Objects.equals(user.podId(), pod.getId())))
                .map(Pod::getId)
                .collect(Collectors.toSet());

        List<Employee> visibleEmployees = allEmployees.stream()
                .filter(e -> visibleEmployeeIds.contains(e.getId()))
                .toList();
        List<Pod> visiblePods = allPods.stream()
                .filter(p -> visiblePodIds.contains(p.getId()))
                .toList();
        List<Brand> visibleBrands = allBrands.stream()
                .filter(b -> visibleBrandIds.contains(b.getId()))
                .toList();
        List<BrandProcess> visibleBrandProcesses = allBrandProcesses.stream()
                .filter(bp -> visibleBrandProcessIds.contains(bp.getId()))
                .toList();
        List<Assignment> visibleAssignments = allAssignments.stream()
                .filter(a -> visibleEmployeeIds.contains(a.getEmployeeId()))
                .toList();
        List<WeeklyOffPolicy> visiblePolicies = allPolicies.stream()
                .filter(p -> visibleEmployeeIds.contains(p.getEmployeeId()))
                .toList();
        List<PublicHoliday> visibleHolidays = allHolidays.stream()
                .filter(h -> user.isAdmin()
                        || h.isCompanyWide()
                        || visibleBrandIds.contains(h.getBrandId()))
                .toList();
        List<CoverageOverride> visibleOverrides = allOverrides.stream()
                .filter(o -> visibleBrandProcessIds.contains(o.getBrandProcessId()))
                .toList();

        Map<Long, Employee> employeeById = index(allEmployees, Employee::getId);
        Map<Long, Pod> podById = index(allPods, Pod::getId);
        Map<Long, Brand> brandById = index(allBrands, Brand::getId);
        Map<Long, BusinessProcess> processById = index(allProcesses, BusinessProcess::getId);
        Map<Long, BrandProcess> brandProcessById = index(allBrandProcesses, BrandProcess::getId);
        Map<Long, OperatingCalendar> calendarById = index(allCalendars, OperatingCalendar::getId);

        Map<Long, String> brandProcessLabel = new LinkedHashMap<>();
        for (BrandProcess bp : allBrandProcesses) {
            Brand brand = brandById.get(bp.getBrandId());
            BusinessProcess process = processById.get(bp.getProcessId());
            String brandName = brand == null ? "Brand " + bp.getBrandId() : brand.getName();
            String processName = process == null ? "Process " + bp.getProcessId() : process.getName();
            brandProcessLabel.put(bp.getId(), brandName + " / " + processName);
        }

        Map<Long, List<Assignment>> assignmentsByEmployee = allAssignments.stream()
                .collect(Collectors.groupingBy(Assignment::getEmployeeId,
                        LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<Assignment>> assignmentsByBrandProcess = allAssignments.stream()
                .collect(Collectors.groupingBy(Assignment::getBrandProcessId,
                        LinkedHashMap::new, Collectors.toList()));

        return new Snapshot(
                visibleEmployees,
                visiblePods,
                visibleBrands,
                allProcesses,
                visibleBrandProcesses,
                allCalendars,
                visibleAssignments,
                visiblePolicies,
                visibleHolidays,
                visibleOverrides,
                visibleEmployeeIds,
                visibleBrandProcessIds,
                visibleBrandIds,
                visiblePodIds,
                employeeById,
                podById,
                brandById,
                processById,
                brandProcessById,
                calendarById,
                brandProcessLabel,
                assignmentsByEmployee,
                assignmentsByBrandProcess);
    }

    private static Set<Long> visibleEmployeeIds(CurrentUser user, List<Employee> allEmployees) {
        if (user.isAdmin()) {
            return allEmployees.stream().map(Employee::getId).collect(Collectors.toSet());
        }
        if (user.isPodLead()) {
            return allEmployees.stream()
                    .filter(e -> Objects.equals(e.getPodId(), user.podId()))
                    .map(Employee::getId)
                    .collect(Collectors.toSet());
        }
        if (user.employeeId() == null) {
            return Set.of();
        }
        return Set.of(user.employeeId());
    }

    private static <T> Map<Long, T> index(List<T> values, Function<T, Long> id) {
        Map<Long, T> map = new HashMap<>();
        for (T value : values) {
            map.put(id.apply(value), value);
        }
        return map;
    }

    public record Snapshot(
            List<Employee> employees,
            List<Pod> pods,
            List<Brand> brands,
            List<BusinessProcess> processes,
            List<BrandProcess> brandProcesses,
            List<OperatingCalendar> calendars,
            List<Assignment> assignments,
            List<WeeklyOffPolicy> weeklyOffPolicies,
            List<PublicHoliday> holidays,
            List<CoverageOverride> overrides,
            Set<Long> visibleEmployeeIds,
            Set<Long> visibleBrandProcessIds,
            Set<Long> visibleBrandIds,
            Set<Long> visiblePodIds,
            Map<Long, Employee> employeeById,
            Map<Long, Pod> podById,
            Map<Long, Brand> brandById,
            Map<Long, BusinessProcess> processById,
            Map<Long, BrandProcess> brandProcessById,
            Map<Long, OperatingCalendar> calendarById,
            Map<Long, String> brandProcessLabel,
            Map<Long, List<Assignment>> assignmentsByEmployee,
            Map<Long, List<Assignment>> assignmentsByBrandProcess) {

        public String employeeName(Long id) {
            Employee employee = id == null ? null : employeeById.get(id);
            return employee == null ? null : employee.getFullName();
        }

        public String podName(Long id) {
            Pod pod = id == null ? null : podById.get(id);
            return pod == null ? null : pod.getName();
        }

        public String brandName(Long id) {
            Brand brand = id == null ? null : brandById.get(id);
            return brand == null ? null : brand.getName();
        }

        public String processName(Long id) {
            BusinessProcess process = id == null ? null : processById.get(id);
            return process == null ? null : process.getName();
        }

        public List<Employee> visibleEmployeesSorted() {
            List<Employee> sorted = new ArrayList<>(employees);
            sorted.sort((a, b) -> {
                int byPod = Long.compare(a.getPodId(), b.getPodId());
                return byPod != 0 ? byPod : a.getFullName().compareToIgnoreCase(b.getFullName());
            });
            return sorted;
        }
    }
}
