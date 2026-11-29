package in.datastraw.roster.repository;

import in.datastraw.roster.domain.OperatingCalendar;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OperatingCalendarRepository extends JpaRepository<OperatingCalendar, Long> {

    List<OperatingCalendar> findAllByOrderByIdAsc();
}
