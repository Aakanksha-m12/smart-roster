package in.datastraw.roster.web;

import in.datastraw.roster.service.RosterAdjustmentService;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffCredit;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffCreditRequest;
import in.datastraw.roster.web.dto.RosterAdjustmentDtos.CompOffSummary;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/comp-off")
public class CompOffController {

    private final RosterAdjustmentService adjustments;

    public CompOffController(RosterAdjustmentService adjustments) {
        this.adjustments = adjustments;
    }

    @GetMapping
    public List<CompOffCredit> list() {
        return adjustments.credits();
    }

    @GetMapping("/{employeeId}")
    public CompOffSummary forEmployee(@PathVariable long employeeId) {
        return adjustments.credits(employeeId);
    }

    @PostMapping("/credits")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public CompOffCredit grant(@Valid @RequestBody CompOffCreditRequest request) {
        return adjustments.grantCredit(request);
    }
}
