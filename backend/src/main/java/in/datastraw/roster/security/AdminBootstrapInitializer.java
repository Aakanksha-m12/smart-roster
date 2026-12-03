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
 * Creates the very first administrator on an empty deployment.
 *
 * Demo users are deliberately off in production, which used to leave a fresh database with
 * no way to log in. Setting {@code APP_BOOTSTRAP_ADMIN_EMAIL} and
 * {@code APP_BOOTSTRAP_ADMIN_PASSWORD} provisions one ADMIN account on the first start.
 * The account is forced to change its password, and the initializer does nothing once any
 * user exists, so restarting the container cannot reset credentials.
 */
@Component
@ConditionalOnProperty(name = "app.bootstrap-admin.email")
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;

    public AdminBootstrapInitializer(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
            @Value("${app.bootstrap-admin.email}") String email,
            @Value("${app.bootstrap-admin.password:}") String password) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email == null || email.isBlank()) {
            return;
        }
        if (password == null || password.isBlank()) {
            log.warn("APP_BOOTSTRAP_ADMIN_EMAIL is set but APP_BOOTSTRAP_ADMIN_PASSWORD is "
                    + "blank; no administrator was created.");
            return;
        }
        /*
         * The bootstrap password is the only credential on a fresh production database.
         * Refusing a weak one at startup is safer than creating an administrator that the
         * password policy would reject at change-password time.
         */
        try {
            PasswordPolicy.validate(password);
        } catch (RuntimeException e) {
            throw new IllegalStateException("APP_BOOTSTRAP_ADMIN_PASSWORD does not satisfy "
                    + "the password policy: " + e.getMessage(), e);
        }
        Integer count = jdbc.queryForObject("select count(*) from app_user", Integer.class);
        if (count != null && count > 0) {
            return;
        }
        jdbc.update("""
                insert into app_user
                    (email, password_hash, display_name, role, employee_id, pod_id,
                     enabled, must_change_password)
                values (?, ?, ?, 'ADMIN', null, null, true, true)
                """, email, passwordEncoder.encode(password), "Administrator");
        log.info("Bootstrap administrator {} created; the password must be changed on first login.",
                email);
    }
}
