package in.datastraw.roster.repository;

import in.datastraw.roster.domain.LeaveRequest;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {

    /**
     * Only APPROVED leave that overlaps the month. PENDING is deliberately absent:
     * a request nobody has approved must not reduce cover.
     */
    List<LeaveRequest> findByStatusAndFromDateLessThanEqualAndToDateGreaterThanEqual(
            String status, LocalDate to, LocalDate from);

    List<LeaveRequest> findByStatusOrderByIdAsc(String status);

    List<LeaveRequest> findAllByOrderByFromDateAscIdAsc();
}
