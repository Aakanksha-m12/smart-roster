package in.datastraw.roster.repository;

import in.datastraw.roster.domain.CoverageOverride;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoverageOverrideRepository extends JpaRepository<CoverageOverride, Long> {

    List<CoverageOverride> findByDayBetweenOrderByDayAsc(LocalDate from, LocalDate to);
}
