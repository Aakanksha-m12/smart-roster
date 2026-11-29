package in.datastraw.roster.repository;

import in.datastraw.roster.domain.AvailabilityBlock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AvailabilityBlockRepository extends JpaRepository<AvailabilityBlock, Long> {

    @Query("""
            select b from AvailabilityBlock b
            where b.fromDate <= :to and b.toDate >= :from
            order by b.employeeId, b.fromDate
            """)
    List<AvailabilityBlock> findOverlapping(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
