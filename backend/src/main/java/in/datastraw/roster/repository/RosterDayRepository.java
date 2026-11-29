package in.datastraw.roster.repository;

import in.datastraw.roster.domain.RosterDay;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RosterDayRepository extends JpaRepository<RosterDay, Long> {

    List<RosterDay> findByRosterIdOrderByEmployeeIdAscDayAsc(Long rosterId);

    long countByRosterId(Long rosterId);

    long countByRosterIdAndStatus(Long rosterId, String status);

    long countByRosterIdAndEmployeeIdAndStatus(Long rosterId, Long employeeId, String status);
}
