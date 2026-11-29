package in.datastraw.roster.web;

import in.datastraw.roster.service.MasterDataQueryService;
import in.datastraw.roster.web.dto.MasterDataDtos.MasterData;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/master-data")
public class MasterDataController {

    private final MasterDataQueryService masterData;

    public MasterDataController(MasterDataQueryService masterData) {
        this.masterData = masterData;
    }

    @GetMapping
    public MasterData get() {
        return masterData.get();
    }
}
