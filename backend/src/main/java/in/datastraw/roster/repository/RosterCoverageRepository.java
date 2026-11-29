package in.datastraw.roster.repository;

import in.datastraw.roster.domain.RosterCoverage;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RosterCoverageRepository extends JpaRepository<RosterCoverage, RosterCoverage.Key> {

    List<RosterCoverage> findByRosterIdOrderByDayAscBrandProcessIdAsc(Long rosterId);

    Optional<RosterCoverage> findByRosterIdAndBrandProcessIdAndDay(
            Long rosterId, Long brandProcessId, LocalDate day);

    long countByRosterId(Long rosterId);
}
