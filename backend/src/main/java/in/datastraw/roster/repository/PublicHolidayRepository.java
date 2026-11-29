package in.datastraw.roster.repository;

import in.datastraw.roster.domain.PublicHoliday;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PublicHolidayRepository extends JpaRepository<PublicHoliday, Long> {

    List<PublicHoliday> findByDayBetweenOrderByDayAsc(LocalDate from, LocalDate to);
}
