package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Pod;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PodRepository extends JpaRepository<Pod, Long> {

    List<Pod> findAllByOrderByIdAsc();
}
