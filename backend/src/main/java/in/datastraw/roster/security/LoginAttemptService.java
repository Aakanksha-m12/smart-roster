package in.datastraw.roster.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * A small, database-backed login throttle.
 *
 * Keeping the counter in MySQL rather than in memory means a restart cannot be used to
 * reset the window, and a second application instance shares the same view of failed
 * attempts. The window is per account; the IP is recorded for investigation.
 */
@Service
public class LoginAttemptService {

    private final JdbcTemplate jdbc;

    @Value("${app.security.login-max-failures:5}")
    private int maxFailures;

    @Value("${app.security.login-window-minutes:15}")
    private int windowMinutes;

    public LoginAttemptService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isBlocked(String email, String ipAddress) {
        Integer failures = jdbc.queryForObject("""
                select count(*) from login_attempt
                where success = false
                  and attempted_at >= (now() - interval ? minute)
                  and lower(username) = lower(?)
                """, Integer.class, windowMinutes, email);
        return failures != null && failures >= maxFailures;
    }

    public void record(String email, String ipAddress, boolean success) {
        jdbc.update("""
                insert into login_attempt (username, ip_address, success)
                values (?, ?, ?)
                """, email, ipAddress, success);
    }
}
