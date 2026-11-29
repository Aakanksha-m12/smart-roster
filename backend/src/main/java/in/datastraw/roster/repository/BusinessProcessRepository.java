package in.datastraw.roster.repository;

import in.datastraw.roster.domain.BusinessProcess;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BusinessProcessRepository extends JpaRepository<BusinessProcess, Long> {

    List<BusinessProcess> findAllByOrderByIdAsc();
}
