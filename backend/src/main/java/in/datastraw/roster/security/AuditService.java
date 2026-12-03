package in.datastraw.roster.security;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Append-only audit trail. The database grant for roster_app allows SELECT and INSERT
 * only on audit_log, so an application bug cannot rewrite history.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final CurrentUserService currentUsers;
    private final boolean trustForwardedHeaders;

    public AuditService(JdbcTemplate jdbc, ObjectMapper objectMapper,
            CurrentUserService currentUsers,
            @Value("${app.security.trust-forwarded-headers:false}") boolean trustForwardedHeaders) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.currentUsers = currentUsers;
        this.trustForwardedHeaders = trustForwardedHeaders;
    }

    public void record(String action, String entityType, Object entityId, Map<String, Object> detail) {
        CurrentUser user = currentUsers.current().orElse(null);
        String label = user == null
                ? "anonymous"
                : user.displayName() + " <" + user.email() + ">";
        String json = toJson(detail);
        jdbc.update("""
                insert into audit_log
                    (actor_user_id, actor_label, action, entity_type, entity_id, detail, ip_address)
                values (?, ?, ?, ?, ?, ?, ?)
                """,
                user == null ? null : user.id(),
                truncate(label, 120),
                truncate(action, 60),
                truncate(entityType, 40),
                entityId == null ? null : truncate(entityId.toString(), 40),
                json,
                clientIp());
    }

    private String toJson(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(detail);
        } catch (JacksonException e) {
            log.warn("Could not serialise audit detail", e);
            return null;
        }
    }

    private String clientIp() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        HttpServletRequest request = attributes.getRequest();
        /*
         * Only trust the header when a known proxy is in front of the app. Otherwise a
         * caller can write any address it likes into the audit trail, which defeats the
         * point of recording one.
         */
        if (trustForwardedHeaders) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String first = forwarded.split(",")[0].trim();
                return truncate(first, 45);
            }
        }
        return truncate(request.getRemoteAddr(), 45);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
