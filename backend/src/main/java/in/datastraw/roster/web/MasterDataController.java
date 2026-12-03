package in.datastraw.roster.web;

import in.datastraw.roster.service.MasterDataCommandService;
import in.datastraw.roster.service.MasterDataQueryService;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.AssignmentRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.BrandProcessCreateRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.BrandProcessSettingsRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.BrandRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.CalendarImpact;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.CoverageOverrideRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.EligibilityRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.EmployeeRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.HolidayRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.OperatingCalendarRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.PodRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.ProcessRequest;
import in.datastraw.roster.web.dto.MasterDataCommandDtos.WeeklyOffRequest;
import in.datastraw.roster.web.dto.MasterDataDtos.MasterData;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
/**
 * Master data is readable by everyone (scoped by role) but writable only by an
 * administrator. Each mutation returns the refreshed snapshot so the client never has
 * to guess what the new state is.
 */
@RestController
@RequestMapping("/api/master-data")
public class MasterDataController {

    private final MasterDataQueryService masterData;
    private final MasterDataCommandService commands;

    public MasterDataController(MasterDataQueryService masterData,
            MasterDataCommandService commands) {
        this.masterData = masterData;
        this.commands = commands;
    }

    @GetMapping
    public MasterData get() {
        return masterData.get();
    }

    // ---------------------------------------------------------------- pods

    @PostMapping("/pods")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createPod(@Valid @RequestBody PodRequest request) {
        commands.createPod(request);
        return masterData.get();
    }

    @PatchMapping("/pods/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updatePod(@PathVariable long id, @Valid @RequestBody PodRequest request) {
        commands.updatePod(id, request);
        return masterData.get();
    }

    @DeleteMapping("/pods/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePod(@PathVariable long id) {
        commands.deletePod(id);
    }

    // -------------------------------------------------------------- brands

    @PostMapping("/brands")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createBrand(@Valid @RequestBody BrandRequest request) {
        commands.createBrand(request);
        return masterData.get();
    }

    @PatchMapping("/brands/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateBrand(@PathVariable long id, @Valid @RequestBody BrandRequest request) {
        commands.updateBrand(id, request);
        return masterData.get();
    }

    @DeleteMapping("/brands/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBrand(@PathVariable long id) {
        commands.deleteBrand(id);
    }

    // ----------------------------------------------------------- processes

    @PostMapping("/processes")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createProcess(@Valid @RequestBody ProcessRequest request) {
        commands.createProcess(request);
        return masterData.get();
    }

    @PatchMapping("/processes/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateProcess(@PathVariable long id,
            @Valid @RequestBody ProcessRequest request) {
        commands.updateProcess(id, request);
        return masterData.get();
    }

    @DeleteMapping("/processes/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProcess(@PathVariable long id) {
        commands.deleteProcess(id);
    }

    // ----------------------------------------------------------- employees

    @PostMapping("/employees")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createEmployee(@Valid @RequestBody EmployeeRequest request) {
        commands.createEmployee(request);
        return masterData.get();
    }

    @PatchMapping("/employees/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateEmployee(@PathVariable long id,
            @Valid @RequestBody EmployeeRequest request) {
        commands.updateEmployee(id, request);
        return masterData.get();
    }

    @DeleteMapping("/employees/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEmployee(@PathVariable long id) {
        commands.deleteEmployee(id);
    }

    // --------------------------------------------------------- assignments

    @PostMapping("/assignments")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createAssignment(@Valid @RequestBody AssignmentRequest request) {
        commands.createAssignment(request);
        return masterData.get();
    }

    @PatchMapping("/assignments/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateAssignment(@PathVariable long id,
            @Valid @RequestBody AssignmentRequest request) {
        commands.updateAssignment(id, request);
        return masterData.get();
    }

    @DeleteMapping("/assignments/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAssignment(@PathVariable long id) {
        commands.deleteAssignment(id);
    }

    // ------------------------------------------------------------ holidays

    @PostMapping("/holidays")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createHoliday(@Valid @RequestBody HolidayRequest request) {
        commands.createHoliday(request);
        return masterData.get();
    }

    @PatchMapping("/holidays/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateHoliday(@PathVariable long id,
            @Valid @RequestBody HolidayRequest request) {
        commands.updateHoliday(id, request);
        return masterData.get();
    }

    @DeleteMapping("/holidays/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteHoliday(@PathVariable long id) {
        commands.deleteHoliday(id);
    }

    // ---------------------------------------------------- weekly-off policy

    @PutMapping("/weekly-off/{employeeId}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData upsertWeeklyOff(@PathVariable long employeeId,
            @Valid @RequestBody WeeklyOffRequest request) {
        commands.upsertWeeklyOff(employeeId, request);
        return masterData.get();
    }

    // ------------------------------------------------- brand-process rules

    @PatchMapping("/brand-processes/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateBrandProcess(@PathVariable long id,
            @Valid @RequestBody BrandProcessSettingsRequest request) {
        commands.updateBrandProcess(id, request);
        return masterData.get();
    }

    @PostMapping("/brand-processes")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createBrandProcess(@Valid @RequestBody BrandProcessCreateRequest request) {
        commands.createBrandProcess(request);
        return masterData.get();
    }

    @DeleteMapping("/brand-processes/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBrandProcess(@PathVariable long id) {
        commands.deleteBrandProcess(id);
    }

    // -------------------------------------------------- operating calendars

    @PostMapping("/operating-calendars")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createCalendar(@Valid @RequestBody OperatingCalendarRequest request) {
        commands.createOperatingCalendar(request);
        return masterData.get();
    }

    @PatchMapping("/operating-calendars/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateCalendar(@PathVariable long id,
            @Valid @RequestBody OperatingCalendarRequest request) {
        commands.updateOperatingCalendar(id, request);
        return masterData.get();
    }

    @DeleteMapping("/operating-calendars/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCalendar(@PathVariable long id) {
        commands.deleteOperatingCalendar(id);
    }

    @GetMapping("/operating-calendars/{id}/impact")
    /*
     * The impact is company-wide: it counts every brand-process on the calendar and every
     * published working day, not just the caller's pod. Pod leads do not edit calendars, so
     * only an administrator needs the number.
     */
    @PreAuthorize("hasRole('ADMIN')")
    public CalendarImpact calendarImpact(@PathVariable long id) {
        return commands.calendarImpact(id);
    }

    // ---------------------------------------------------- coverage overrides

    @PostMapping("/coverage-overrides")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData upsertCoverageOverride(@Valid @RequestBody CoverageOverrideRequest request) {
        commands.upsertCoverageOverride(request);
        return masterData.get();
    }

    @DeleteMapping("/coverage-overrides/{brandProcessId}/{day}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCoverageOverride(@PathVariable long brandProcessId,
            @PathVariable LocalDate day) {
        commands.deleteCoverageOverride(brandProcessId, day);
    }

    // ----------------------------------------------------------- eligibility

    @PostMapping("/eligibility")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData createEligibility(@Valid @RequestBody EligibilityRequest request) {
        commands.createEligibility(request);
        return masterData.get();
    }

    @PutMapping("/eligibility/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MasterData updateEligibility(@PathVariable long id,
            @Valid @RequestBody EligibilityRequest request) {
        commands.updateEligibility(id, request);
        return masterData.get();
    }

    @DeleteMapping("/eligibility/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEligibility(@PathVariable long id) {
        commands.deleteEligibility(id);
    }
}
