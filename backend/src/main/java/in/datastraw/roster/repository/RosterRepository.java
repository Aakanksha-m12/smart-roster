package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Roster;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RosterRepository extends JpaRepository<Roster, Long> {

    @Query("select coalesce(max(r.version), 0) from Roster r where r.rosterMonth = :month")
    int maxVersion(@Param("month") String month);

    List<Roster> findByRosterMonthOrderByVersionDesc(String month);

    Optional<Roster> findByRosterMonthAndVersion(String month, int version);

    List<Roster> findAllByOrderByRosterMonthDescVersionDesc();
}
