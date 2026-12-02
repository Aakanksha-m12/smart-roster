package in.datastraw.roster.web;

import in.datastraw.roster.service.LeaveService;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveCreateRequest;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveDecisionRequest;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveDecisionResult;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveImpact;
import in.datastraw.roster.web.dto.LeaveDtos.LeavePreview;
import in.datastraw.roster.web.dto.LeaveDtos.LeaveRow;
import jakarta.validation.Valid;
import java.time.YearMonth;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/leave")
public class LeaveController {

    private final LeaveService leaveService;

    public LeaveController(LeaveService leaveService) {
        this.leaveService = leaveService;
    }

    @GetMapping
    public List<LeaveRow> list(@RequestParam(required = false) String month) {
        YearMonth parsed = month == null || month.isBlank() ? null : MonthParser.parse(month);
        return leaveService.list(parsed);
    }

    @GetMapping("/impact")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public LeaveImpact impact(@RequestParam String month) {
        return leaveService.impact(MonthParser.parse(month));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LeaveRow create(@Valid @RequestBody LeaveCreateRequest request) {
        return leaveService.create(request);
    }

    @PostMapping("/preview")
    public LeavePreview preview(@Valid @RequestBody LeaveCreateRequest request) {
        return leaveService.preview(request);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','POD_LEAD')")
    public LeaveDecisionResult decide(@PathVariable long id,
            @Valid @RequestBody LeaveDecisionRequest request) {
        return leaveService.decide(id, request);
    }
}
