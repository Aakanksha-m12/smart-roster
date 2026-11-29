package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A delivery pod. Employees belong to exactly one pod, and a pod lead is an employee.
 *
 * The lead is stored as a plain id rather than a {@code @ManyToOne} because pod and
 * employee reference each other (pod.lead_employee_id -> employee.id and
 * employee.pod_id -> pod.id). Keeping one side as an id avoids a circular fetch and
 * keeps the entity usable without a session.
 */
@Entity
@Table(name = "pod")
public class Pod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(length = 255)
    private String description;

    @Column(name = "lead_employee_id")
    private Long leadEmployeeId;

    protected Pod() {
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Long getLeadEmployeeId() {
        return leadEmployeeId;
    }
}
