package in.datastraw.roster.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * A person who can be rostered.
 *
 * Employment status and employment type are stored as strings. MySQL's native ENUM
 * is validated by the database, and mapping it as a Java enum would make Hibernate's
 * schema validation depend on the exact enum declaration order. Converting at the
 * boundary keeps the mapping strict without that coupling.
 */
@Entity
@Table(name = "employee")
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 16)
    private String code;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "pod_id", nullable = false)
    private Long podId;

    @Column(name = "role_title", length = 60)
    private String roleTitle;

    @Column(name = "employment_type", nullable = false, length = 20)
    private String employmentType;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "joined_on")
    private LocalDate joinedOn;

    protected Employee() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public Long getPodId() {
        return podId;
    }

    public String getRoleTitle() {
        return roleTitle;
    }

    public String getEmploymentType() {
        return employmentType;
    }

    public String getStatus() {
        return status;
    }

    public LocalDate getJoinedOn() {
        return joinedOn;
    }

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }

    public boolean isBench() {
        return "BENCH".equals(status);
    }
}
