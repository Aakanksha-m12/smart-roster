package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Assignment;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AssignmentRepository extends JpaRepository<Assignment, Long> {

    /**
     * Assignments that overlap the requested month. Filtering in SQL keeps the engine
     * input small even when the assignment table grows to years of history.
     */
    @Query("""
            select a from Assignment a
            where a.effectiveFrom <= :to
              and (a.effectiveTo is null or a.effectiveTo >= :from)
            order by a.employeeId, a.brandProcessId
            """)
    List<Assignment> findOverlapping(@Param("from") LocalDate from, @Param("to") LocalDate to);

    List<Assignment> findAllByOrderByEmployeeIdAscBrandProcessIdAsc();
}
