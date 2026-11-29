package in.datastraw.roster.repository;

import in.datastraw.roster.domain.Employee;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    List<Employee> findAllByOrderByIdAsc();

    List<Employee> findByStatusOrderByIdAsc(String status);

    Optional<Employee> findByCode(String code);
}
