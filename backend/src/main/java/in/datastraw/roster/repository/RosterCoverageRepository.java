package in.datastraw.roster.repository;

import in.datastraw.roster.domain.RosterCoverage;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RosterCoverageRepository extends JpaRepository<RosterCoverage, RosterCoverage.Key> {

    List<RosterCoverage> findByRosterIdOrderByDayAscBrandProcessIdAsc(Long rosterId);

    long countByRosterId(Long rosterId);
}
