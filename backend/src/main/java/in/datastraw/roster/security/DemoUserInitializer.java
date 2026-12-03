package in.datastraw.roster.security;

import java.security.SecureRandom;
import java.util.Base64;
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
 * Creates the five demonstration accounts on an empty app_user table.
 *
 * The accounts are opt-in: {@code app.demo-users.enabled} is false in the base
 * configuration and only the local profile turns it on. Passwords come from the
 * environment ({@code DEMO_ADMIN_PASSWORD}, ...) so no working credential is committed
 * to the repository. When a password is not supplied the initializer generates a random
 * one and logs it once, which keeps a local checkout usable without shipping a default.
 *
 * A production deployment leaves the flag off and provisions real accounts out of band.
 */
@Component
@ConditionalOnProperty(name = "app.demo-users.enabled", havingValue = "true")
public class DemoUserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUserInitializer.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final String adminPassword;
    private final String leadPassword;
    private final String employeePassword;

    public DemoUserInitializer(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
            @Value("${app.demo-users.admin-password:}") String adminPassword,
            @Value("${app.demo-users.lead-password:}") String leadPassword,
            @Value("${app.demo-users.employee-password:}") String employeePassword) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.adminPassword = adminPassword;
        this.leadPassword = leadPassword;
        this.employeePassword = employeePassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer count = jdbc.queryForObject("select count(*) from app_user", Integer.class);
        if (count != null && count > 0) {
            return;
        }
        String admin = resolve("DEMO_ADMIN_PASSWORD", adminPassword, "admin@datastraw.in");
        String lead = resolve("DEMO_LEAD_PASSWORD", leadPassword, "*.lead@datastraw.in");
        String employee = resolve("DEMO_EMPLOYEE_PASSWORD", employeePassword, "employee@datastraw.in");

        insert("admin@datastraw.in", admin, "Priya Admin", "ADMIN", null, null);
        /*
         * A second administrator means a manager or employee-linked account always has
         * someone else to decide their leave. Production creates its second admin through
         * Accounts.
         */
        insert("admin2@datastraw.in", admin, "Nisha Admin", "ADMIN", null, null);
        insert("alpha.lead@datastraw.in", lead, "Rhea Nair", "POD_LEAD", 1L, 1L);
        insert("beta.lead@datastraw.in", lead, "Kabir Menon", "POD_LEAD", 2L, 2L);
        insert("employee@datastraw.in", employee, "Arjun Rao", "EMPLOYEE", 7L, 1L);
        log.info("Demo users created. Set DEMO_*_PASSWORD to choose the passwords; "
                + "never enable demo users in production.");
    }

    /**
     * Returns the configured password, or a random one. Logging the generated password is
     * deliberate: it is the only way a developer can log in on a fresh checkout, and it is
     * printed once at startup rather than stored in source control.
     */
    private String resolve(String envName, String configured, String account) {
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        String generated = randomPassword();
        log.warn("No {} set. Generated a one-time password for {}: {}", envName, account, generated);
        return generated;
    }

    private static String randomPassword() {
        byte[] bytes = new byte[18];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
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
