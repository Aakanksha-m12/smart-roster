package in.datastraw.roster.repository;

import in.datastraw.roster.domain.BrandProcess;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BrandProcessRepository extends JpaRepository<BrandProcess, Long> {

    List<BrandProcess> findAllByOrderByIdAsc();
}
