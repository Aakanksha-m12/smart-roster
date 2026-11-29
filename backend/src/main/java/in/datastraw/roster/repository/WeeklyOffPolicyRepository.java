package in.datastraw.roster.repository;

import in.datastraw.roster.domain.WeeklyOffPolicy;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WeeklyOffPolicyRepository extends JpaRepository<WeeklyOffPolicy, Long> {

    List<WeeklyOffPolicy> findAll();
}
