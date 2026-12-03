package in.datastraw.roster.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The single answer to "who can serve this process, and who already owns it?".
 *
 * An employee serves a process either through a monthly assignment or through
 * employee_eligibility (trained or primary skill). Assignment is what the roster
 * schedules; eligibility is what relief and backup suggestions may use. Keeping both
 * here is what lets the engine distinguish a qualified backup from an assigned owner.
 */
public final class AssignmentIndex {

    private final Map<Long, List<EngineInput.AssignmentDef>> byEmployee = new HashMap<>();
    private final Map<Long, List<EngineInput.EligibilityDef>> eligibilityByEmployee = new HashMap<>();
    private final Map<Long, List<EngineInput.EligibilityDef>> eligibilityByProcess = new HashMap<>();
    private final Map<Long, EngineInput.BrandProcessDef> processById = new HashMap<>();
    private final Map<Long, List<EngineInput.BrandProcessDef>> processesByBrand = new LinkedHashMap<>();

    public AssignmentIndex(EngineInput input) {
        for (EngineInput.AssignmentDef a : input.assignments()) {
            byEmployee.computeIfAbsent(a.employeeId(), k -> new ArrayList<>()).add(a);
        }
        for (EngineInput.EligibilityDef e : input.eligibility()) {
            eligibilityByEmployee.computeIfAbsent(e.employeeId(), k -> new ArrayList<>()).add(e);
            eligibilityByProcess.computeIfAbsent(e.processId(), k -> new ArrayList<>()).add(e);
        }
        for (EngineInput.BrandProcessDef bp : input.brandProcesses()) {
            processById.put(bp.id(), bp);
            processesByBrand.computeIfAbsent(bp.brandId(), k -> new ArrayList<>()).add(bp);
        }
    }

    public List<EngineInput.AssignmentDef> assignmentsOf(long employeeId) {
        return byEmployee.getOrDefault(employeeId, List.of());
    }

    public boolean hasAnyAssignment(long employeeId) {
        return !assignmentsOf(employeeId).isEmpty();
    }

    public boolean assignedTo(long employeeId, long brandProcessId, LocalDate day) {
        for (EngineInput.AssignmentDef a : assignmentsOf(employeeId)) {
            if (a.brandProcessId() == brandProcessId && a.activeOn(day)) {
                return true;
            }
        }
        return false;
    }

    /**
     * PRIMARY and TRAINED count as independent coverage. SHADOW does not: a shadow
     * observes, so treating them as a qualified owner would make coverage look better
     * than it is. SHADOW is still available to suggestions as a learning slot.
     */
    public boolean eligibleForProcess(long employeeId, long processId) {
        for (EngineInput.EligibilityDef e : eligibilityByEmployee.getOrDefault(employeeId, List.of())) {
            if (e.processId() == processId && countsAsCoverage(e.level())) {
                return true;
            }
        }
        return false;
    }

    /** True when the employee is linked to the process but only at SHADOW level. */
    public boolean shadowOnlyForProcess(long employeeId, long processId) {
        boolean shadow = false;
        for (EngineInput.EligibilityDef e : eligibilityByEmployee.getOrDefault(employeeId, List.of())) {
            if (e.processId() != processId) {
                continue;
            }
            if (countsAsCoverage(e.level())) {
                return false;
            }
            if ("SHADOW".equalsIgnoreCase(e.level())) {
                shadow = true;
            }
        }
        return shadow;
    }

    /** The strongest coverage level the employee holds for a process, or null. */
    public String eligibilityLevel(long employeeId, long processId) {
        String best = null;
        for (EngineInput.EligibilityDef e : eligibilityByEmployee.getOrDefault(employeeId, List.of())) {
            if (e.processId() != processId) {
                continue;
            }
            if ("PRIMARY".equalsIgnoreCase(e.level())) {
                return "PRIMARY";
            }
            if (countsAsCoverage(e.level())) {
                best = "TRAINED";
            } else if (best == null && "SHADOW".equalsIgnoreCase(e.level())) {
                best = "SHADOW";
            }
        }
        return best;
    }

    private static boolean countsAsCoverage(String level) {
        return "PRIMARY".equalsIgnoreCase(level) || "TRAINED".equalsIgnoreCase(level);
    }

    public boolean canServeBrand(long employeeId, long brandId, LocalDate day, DemandGrid grid) {
        return !openCoverableProcesses(employeeId, brandId, day, grid).isEmpty();
    }

    /**
     * Processes of a brand this employee can cover: an active assignment, or a trained
     * eligibility link, to a process that is open that day. Relief uses the same list.
     */
    public List<Long> openCoverableProcesses(long employeeId, long brandId, LocalDate day,
            DemandGrid grid) {
        List<Long> out = new ArrayList<>(2);
        for (EngineInput.BrandProcessDef bp : processesByBrand.getOrDefault(brandId, List.of())) {
            if (grid.required(bp.id(), day) <= 0) {
                continue;
            }
            if (assignedTo(employeeId, bp.id(), day)
                    || eligibleForProcess(employeeId, bp.processId())) {
                out.add(bp.id());
            }
        }
        return out;
    }

    /** Processes of a brand the employee is assigned to and that are open that day. */
    public List<Long> openAssignedProcesses(long employeeId, long brandId, LocalDate day,
            DemandGrid grid) {
        List<Long> out = new ArrayList<>(2);
        for (EngineInput.BrandProcessDef bp : processesByBrand.getOrDefault(brandId, List.of())) {
            if (grid.required(bp.id(), day) > 0 && assignedTo(employeeId, bp.id(), day)) {
                out.add(bp.id());
            }
        }
        return out;
    }

    /** True when nobody else is assigned to this process (a sole-owner risk). */
    public boolean isSoleOwner(long brandProcessId, long employeeId, DemandGrid grid) {
        Set<Long> owners = new java.util.HashSet<>();
        for (EngineInput.BrandProcessDef bp : grid.brandProcesses(grid.brandOf(brandProcessId))) {
            if (bp.id() != brandProcessId) {
                continue;
            }
            for (EngineInput.EligibilityDef e : eligibilityByProcess.getOrDefault(bp.processId(), List.of())) {
                // A SHADOW observer is not a second pair of hands.
                if (countsAsCoverage(e.level())) {
                    owners.add(e.employeeId());
                }
            }
        }
        for (EngineInput.AssignmentDef a : byEmployee.values().stream().flatMap(List::stream).toList()) {
            if (a.brandProcessId() == brandProcessId) {
                owners.add(a.employeeId());
            }
        }
        return owners.size() <= 1 && owners.contains(employeeId);
    }

    public List<EngineInput.BrandProcessDef> processesOfBrand(long brandId) {
        return processesByBrand.getOrDefault(brandId, List.of());
    }

    public EngineInput.BrandProcessDef process(long brandProcessId) {
        return processById.get(brandProcessId);
    }
}
