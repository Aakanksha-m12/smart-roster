package in.datastraw.roster.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the four demonstration accounts on an empty app_user table.
 *
 * Passwords are hashed here rather than baked into a migration, so the same code path
 * that checks a login also created the stored hash. Production sets
 * app.demo-users.enabled=false and provisions real accounts out of band.
 */
@Component
@ConditionalOnProperty(name = "app.demo-users.enabled", havingValue = "true", matchIfMissing = true)
public class DemoUserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUserInitializer.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;

    public DemoUserInitializer(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
            @Value("${app.demo-users.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        Integer count = jdbc.queryForObject("select count(*) from app_user", Integer.class);
        if (count != null && count > 0) {
            return;
        }
        insert("admin@datastraw.in", "Admin@12345", "Priya Admin", "ADMIN", null, null);
        insert("alpha.lead@datastraw.in", "PodLead@12345", "Rhea Nair", "POD_LEAD", 1L, 1L);
        insert("beta.lead@datastraw.in", "PodLead@12345", "Kabir Menon", "POD_LEAD", 2L, 2L);
        insert("employee@datastraw.in", "Employee@12345", "Arjun Rao", "EMPLOYEE", 7L, 1L);
        log.info("Demo users created. Credentials are documented in README.md.");
    }

    private void insert(String email, String password, String displayName, String role,
            Long employeeId, Long podId) {
        jdbc.update("""
                insert into app_user
                    (email, password_hash, display_name, role, employee_id, pod_id,
                     enabled, must_change_password)
                values (?, ?, ?, ?, ?, ?, true, false)
                """, email, passwordEncoder.encode(password), displayName, role, employeeId, podId);
    }
}
