package in.datastraw.roster.web;

import in.datastraw.roster.service.AvailabilityService;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityPreview;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityRequest;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityResult;
import in.datastraw.roster.web.dto.AvailabilityDtos.AvailabilityRow;
import jakarta.validation.Valid;
import java.time.YearMonth;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/availability")
public class AvailabilityController {

    private final AvailabilityService availability;

    public AvailabilityController(AvailabilityService availability) {
        this.availability = availability;
    }

    @GetMapping
    public List<AvailabilityRow> list(@RequestParam(required = false) String month) {
        YearMonth parsed = month == null || month.isBlank() ? null : MonthParser.parse(month);
        return availability.list(parsed);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AvailabilityResult create(@Valid @RequestBody AvailabilityRequest request) {
        return availability.create(request);
    }

    @PatchMapping("/{id}")
    public AvailabilityResult update(@PathVariable long id,
            @Valid @RequestBody AvailabilityRequest request) {
        return availability.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        availability.delete(id);
    }

    @PostMapping("/preview")
    public AvailabilityPreview preview(@Valid @RequestBody AvailabilityRequest request) {
        return availability.preview(request);
    }
}
