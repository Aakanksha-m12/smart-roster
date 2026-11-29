package in.datastraw.roster.service;

import in.datastraw.roster.engine.EngineInput;
import in.datastraw.roster.engine.RosterGenerator;
import in.datastraw.roster.engine.RosterPlan;
import java.time.YearMonth;
import org.springframework.stereotype.Service;

/**
 * The one call the web layer needs: month in, persisted roster out.
 *
 * The engine is constructed per run rather than injected, because it holds no state
 * and must stay usable from a plain unit test without a Spring context.
 */
@Service
public class RosterPipelineService {

    private final EngineInputAssembler assembler;
    private final RosterPersistenceService persistence;

    public RosterPipelineService(EngineInputAssembler assembler,
            RosterPersistenceService persistence) {
        this.assembler = assembler;
        this.persistence = persistence;
    }

    public PipelineResult generateAndPersist(YearMonth month, long seed) {
        EngineInput input = assembler.assemble(month, seed);
        RosterPlan plan = new RosterGenerator().generate(input);
        RosterPersistenceService.PersistedRoster persisted = persistence.persist(input, plan);
        return new PipelineResult(input, plan, persisted);
    }

    public record PipelineResult(
            EngineInput input,
            RosterPlan plan,
            RosterPersistenceService.PersistedRoster persisted) {
    }
}
