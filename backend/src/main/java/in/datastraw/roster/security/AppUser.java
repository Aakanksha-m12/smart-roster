package in.datastraw.roster.security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * A login account. Deliberately separate from Employee: not every employee needs a
 * login, and an admin may not be an employee at all.
 *
 * role is stored as a string because MySQL's native ENUM is validated by the database;
 * mapping it as a Java enum would make Hibernate's schema validation depend on the
 * exact declaration order. The service layer converts at the boundary.
 */
@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(nullable = false, length = 20)
    private String role;

    @Column(name = "employee_id")
    private Long employeeId;

    @Column(name = "pod_id")
    private Long podId;

    @Column(nullable = false)
    private Boolean enabled;

    @Column(name = "must_change_password", nullable = false)
    private Boolean mustChangePassword;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    protected AppUser() {
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getRole() {
        return role;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public Long getPodId() {
        return podId;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public Boolean getMustChangePassword() {
        return mustChangePassword;
    }

    public LocalDateTime getLastLoginAt() {
        return lastLoginAt;
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
