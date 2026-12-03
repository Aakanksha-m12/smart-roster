package in.datastraw.roster.service;

import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.security.PasswordPolicy;
import in.datastraw.roster.web.ApiException;
import in.datastraw.roster.web.dto.AccountDtos.AccountRequest;
import in.datastraw.roster.web.dto.AccountDtos.AccountResult;
import in.datastraw.roster.web.dto.AccountDtos.AccountRow;
import in.datastraw.roster.web.dto.AccountDtos.AccountUpdateRequest;
import in.datastraw.roster.web.dto.AccountDtos.ResetPasswordRequest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin-only account provisioning.
 *
 * The product deliberately has no public sign-up: a roster contains client names and
 * staffing plans, so accounts are created by an administrator and handed over with a
 * temporary password. This service is the missing half of that story - create, re-scope,
 * disable and reset without touching SQL.
 */
@Service
public class AccountService {

    private static final Set<String> ROLES = Set.of("ADMIN", "POD_LEAD", "EMPLOYEE");
    private static final String SELECT_SQL = """
            select u.id, u.email, u.display_name, u.role, u.pod_id, p.name as pod_name,
                   u.employee_id, e.full_name as employee_name, u.enabled,
                   u.must_change_password, u.last_login_at, u.created_at
            from app_user u
            left join pod p on p.id = u.pod_id
            left join employee e on e.id = u.employee_id
            """;

    private static final RowMapper<AccountRow> MAPPER = (rs, rowNum) -> new AccountRow(
            rs.getLong("id"),
            rs.getString("email"),
            rs.getString("display_name"),
            rs.getString("role"),
            rs.getObject("pod_id", Long.class),
            rs.getString("pod_name"),
            rs.getObject("employee_id", Long.class),
            rs.getString("employee_name"),
            rs.getBoolean("enabled"),
            rs.getBoolean("must_change_password"),
            rs.getObject("last_login_at", LocalDateTime.class),
            rs.getObject("created_at", LocalDateTime.class));

    private static final char[] ALPHANUMERIC =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray();

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserService currentUsers;
    private final AuditService audit;

    public AccountService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
            CurrentUserService currentUsers, AuditService audit) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.currentUsers = currentUsers;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<AccountRow> list() {
        requireAdmin();
        return jdbc.query(SELECT_SQL + " order by u.display_name, u.email", MAPPER);
    }

    @Transactional
    public AccountResult create(AccountRequest request) {
        requireAdmin();
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String displayName = request.displayName().trim();
        String role = normaliseRole(request.role());
        Scope scope = resolveScope(role, request.podId(), request.employeeId());
        assertEmailFree(email, null);
        assertEmployeeFree(scope.employeeId(), null);

        String temporaryPassword = null;
        String password = blankToNull(request.password());
        if (password == null) {
            password = generatePassword();
            temporaryPassword = password;
        } else {
            PasswordPolicy.validate(password);
        }

        jdbc.update("""
                insert into app_user
                    (email, password_hash, display_name, role, employee_id, pod_id,
                     enabled, must_change_password)
                values (?, ?, ?, ?, ?, ?, true, true)
                """, email, passwordEncoder.encode(password), displayName, role,
                scope.employeeId(), scope.podId());
        Long id = jdbc.queryForObject(
                "select id from app_user where lower(email) = lower(?)", Long.class, email);
        if (id == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "The account was saved but its id could not be read");
        }

        Map<String, Object> detail = new HashMap<>();
        detail.put("email", email);
        detail.put("role", role);
        if (scope.podId() != null) {
            detail.put("podId", scope.podId());
        }
        if (scope.employeeId() != null) {
            detail.put("employeeId", scope.employeeId());
        }
        detail.put("temporaryPassword", temporaryPassword != null);
        audit.record("ACCOUNT_CREATED", "app_user", id, detail);
        return new AccountResult(find(id), temporaryPassword);
    }

    @Transactional
    public AccountRow update(long id, AccountUpdateRequest request) {
        CurrentUser current = requireAdmin();
        AccountRow existing = find(id);
        String role = normaliseRole(request.role());
        Scope scope = resolveScope(role, request.podId(), request.employeeId());
        boolean enabled = Boolean.TRUE.equals(request.enabled());

        if (id == current.id() && !role.equals(existing.role())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "You cannot change your own role. Ask another administrator.");
        }
        if (id == current.id() && !enabled) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "You cannot disable the account you are signed in with.");
        }
        if (existing.enabled() && "ADMIN".equals(existing.role())
                && (!"ADMIN".equals(role) || !enabled)
                && otherEnabledAdmins(id) == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "At least one enabled administrator must remain.");
        }
        assertEmployeeFree(scope.employeeId(), id);

        jdbc.update("""
                update app_user
                set display_name = ?, role = ?, employee_id = ?, pod_id = ?, enabled = ?
                where id = ?
                """, request.displayName().trim(), role, scope.employeeId(), scope.podId(),
                enabled, id);

        boolean roleChanged = !role.equals(existing.role());
        boolean scopeChanged = !Objects.equals(existing.podId(), scope.podId())
                || !Objects.equals(existing.employeeId(), scope.employeeId());
        if (!enabled || roleChanged || scopeChanged) {
            invalidateSessions(existing.email());
        }

        Map<String, Object> detail = new HashMap<>();
        detail.put("email", existing.email());
        detail.put("role", role);
        detail.put("enabled", enabled);
        if (scope.podId() != null) {
            detail.put("podId", scope.podId());
        }
        if (scope.employeeId() != null) {
            detail.put("employeeId", scope.employeeId());
        }
        audit.record("ACCOUNT_UPDATED", "app_user", id, detail);
        return find(id);
    }

    @Transactional
    public AccountResult resetPassword(long id, ResetPasswordRequest request) {
        CurrentUser current = requireAdmin();
        if (id == current.id()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Use Change password for your own account.");
        }
        AccountRow existing = find(id);

        String temporaryPassword = null;
        String password = blankToNull(request.password());
        if (password == null) {
            password = generatePassword();
            temporaryPassword = password;
        } else {
            PasswordPolicy.validate(password);
        }

        jdbc.update("""
                update app_user
                set password_hash = ?, must_change_password = true
                where id = ?
                """, passwordEncoder.encode(password), id);
        /*
         * A reset is usually a response to a lost or leaked credential, so every session
         * that used the old password must die immediately.
         */
        invalidateSessions(existing.email());
        audit.record("ACCOUNT_PASSWORD_RESET", "app_user", id, Map.of("email", existing.email()));
        return new AccountResult(find(id), temporaryPassword);
    }

    private CurrentUser requireAdmin() {
        CurrentUser user = currentUsers.require();
        if (!user.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Only an administrator may manage accounts");
        }
        return user;
    }

    private AccountRow find(long id) {
        List<AccountRow> rows = jdbc.query(SELECT_SQL + " where u.id = ?", MAPPER, id);
        return rows.stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Account " + id + " does not exist"));
    }

    private static String normaliseRole(String value) {
        String role = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(role)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Role must be ADMIN, POD_LEAD or EMPLOYEE");
        }
        return role;
    }

    /**
     * Enforces the scope each role needs. An employee account is always anchored to an
     * employee record, and a pod lead is always anchored to a pod; deriving the pod from
     * the employee stops the two from disagreeing.
     */
    private Scope resolveScope(String role, Long podId, Long employeeId) {
        if ("ADMIN".equals(role)) {
            if (podId != null || employeeId != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "An administrator is company-wide; leave pod and employee blank.");
            }
            return new Scope(null, null);
        }
        if ("POD_LEAD".equals(role)) {
            if (podId == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "A pod lead account must be assigned to a pod.");
            }
            requirePod(podId);
            if (employeeId != null) {
                EmployeeInfo employee = requireEmployee(employeeId);
                if (!Objects.equals(employee.podId(), podId)) {
                    throw new ApiException(HttpStatus.BAD_REQUEST,
                            "The selected employee is not in that pod.");
                }
            }
            return new Scope(podId, employeeId);
        }
        if (employeeId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "An employee account must be linked to an employee record.");
        }
        EmployeeInfo employee = requireEmployee(employeeId);
        if (podId != null && !Objects.equals(podId, employee.podId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The selected employee is not in that pod.");
        }
        return new Scope(employee.podId(), employeeId);
    }

    private void requirePod(long podId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from pod where id = ?", Integer.class, podId);
        if (count == null || count == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Pod " + podId + " does not exist");
        }
    }

    private EmployeeInfo requireEmployee(long employeeId) {
        List<EmployeeInfo> rows = jdbc.query("""
                select id, pod_id, full_name from employee where id = ?
                """, (rs, rowNum) -> new EmployeeInfo(
                        rs.getLong("id"),
                        rs.getLong("pod_id"),
                        rs.getString("full_name")), employeeId);
        return rows.stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Employee " + employeeId + " does not exist"));
    }

    private void assertEmailFree(String email, Long excludeId) {
        Integer count = excludeId == null
                ? jdbc.queryForObject(
                        "select count(*) from app_user where lower(email) = lower(?)",
                        Integer.class, email)
                : jdbc.queryForObject("""
                        select count(*) from app_user
                        where lower(email) = lower(?) and id <> ?
                        """, Integer.class, email, excludeId);
        if (count != null && count > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "An account with that email already exists.");
        }
    }

    private void assertEmployeeFree(Long employeeId, Long excludeId) {
        if (employeeId == null) {
            return;
        }
        Integer count = excludeId == null
                ? jdbc.queryForObject(
                        "select count(*) from app_user where employee_id = ?",
                        Integer.class, employeeId)
                : jdbc.queryForObject("""
                        select count(*) from app_user
                        where employee_id = ? and id <> ?
                        """, Integer.class, employeeId, excludeId);
        if (count != null && count > 0) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "That employee already has a login account.");
        }
    }

    private int otherEnabledAdmins(long excludeId) {
        Integer count = jdbc.queryForObject("""
                select count(*) from app_user
                where role = 'ADMIN' and enabled = true and id <> ?
                """, Integer.class, excludeId);
        return count == null ? 0 : count;
    }

    private void invalidateSessions(String email) {
        jdbc.update("delete from SPRING_SESSION where PRINCIPAL_NAME = ?", email);
    }

    private static String generatePassword() {
        SecureRandom random = new SecureRandom();
        StringBuilder value = new StringBuilder(16);
        // Prefix guarantees the four character classes the policy requires.
        value.append("Aa1!");
        for (int i = 0; i < 12; i++) {
            value.append(ALPHANUMERIC[random.nextInt(ALPHANUMERIC.length)]);
        }
        return value.toString();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record Scope(Long podId, Long employeeId) {
    }

    private record EmployeeInfo(long id, long podId, String fullName) {
    }
}
