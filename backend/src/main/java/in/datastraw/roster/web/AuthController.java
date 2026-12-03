package in.datastraw.roster.web;

import in.datastraw.roster.security.AppUser;
import in.datastraw.roster.security.AppUserDetails;
import in.datastraw.roster.security.AppUserRepository;
import in.datastraw.roster.security.AuditService;
import in.datastraw.roster.security.CurrentUser;
import in.datastraw.roster.security.CurrentUserService;
import in.datastraw.roster.security.LoginAttemptService;
import in.datastraw.roster.security.PasswordPolicy;
import in.datastraw.roster.web.dto.AuthDtos.ChangePasswordRequest;
import in.datastraw.roster.web.dto.AuthDtos.LoginRequest;
import in.datastraw.roster.web.dto.AuthDtos.MeResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final LoginAttemptService loginAttempts;
    private final AuditService audit;
    private final CurrentUserService currentUsers;
    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbc;
    private final boolean trustForwardedHeaders;

    public AuthController(AuthenticationManager authenticationManager,
            SecurityContextRepository securityContextRepository,
            LoginAttemptService loginAttempts, AuditService audit,
            CurrentUserService currentUsers, AppUserRepository users,
            PasswordEncoder passwordEncoder, JdbcTemplate jdbc,
            @Value("${app.security.trust-forwarded-headers:false}") boolean trustForwardedHeaders) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.loginAttempts = loginAttempts;
        this.audit = audit;
        this.currentUsers = currentUsers;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jdbc = jdbc;
        this.trustForwardedHeaders = trustForwardedHeaders;
    }

    /**
     * Also the SPA's CSRF bootstrap: calling this with no session writes the XSRF-TOKEN
     * cookie, which the login POST then echoes in the X-XSRF-TOKEN header.
     */
    @GetMapping("/me")
    public MeResponse me(CsrfToken csrfToken) {
        CurrentUser user = currentUsers.current().orElse(null);
        return new MeResponse(
                user != null,
                user == null ? null : user.id(),
                user == null ? null : user.email(),
                user == null ? null : user.displayName(),
                user == null ? null : user.role(),
                user == null ? null : user.podId(),
                user == null ? null : user.employeeId(),
                user != null && mustChangePassword(),
                csrfToken.getToken(),
                csrfToken.getHeaderName());
    }

    @PostMapping("/login")
    public MeResponse login(@Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest, HttpServletResponse httpResponse,
            CsrfToken csrfToken) {
        String email = request.email().trim();
        String ip = clientIp(httpRequest);
        if (loginAttempts.isBlocked(email, ip) || loginAttempts.isIpBlocked(ip)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many failed login attempts. Try again in a few minutes.");
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, request.password()));
            httpRequest.getSession(true);
            httpRequest.changeSessionId();
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, httpRequest, httpResponse);

            loginAttempts.record(email, ip, true);
            jdbc.update("update app_user set last_login_at = now() where lower(email) = lower(?)", email);
            audit.record("LOGIN", "app_user", null, Map.of("email", email));

            CurrentUser user = currentUsers.require();
            return new MeResponse(true, user.id(), user.email(), user.displayName(), user.role(),
                    user.podId(), user.employeeId(), mustChangePassword(),
                    csrfToken.getToken(), csrfToken.getHeaderName());
        } catch (AuthenticationException e) {
            loginAttempts.record(email, ip, false);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        currentUsers.current().ifPresent(user ->
                audit.record("LOGOUT", "app_user", user.id(), Map.of("email", user.email())));
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        CurrentUser current = currentUsers.require();
        AppUser user = users.findById(current.id())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Account not found"));
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The new password must be different from the current one");
        }
        PasswordPolicy.validate(request.newPassword());
        jdbc.update("""
                update app_user
                set password_hash = ?, must_change_password = false
                where id = ?
                """, passwordEncoder.encode(request.newPassword()), user.getId());
        /*
         * A password change must evict sessions that were opened with the old password.
         * The current session is kept because the caller is still using it; every other
         * SESSION_ID for this principal is deleted from Spring Session's table.
         */
        HttpSession currentSession = httpRequest.getSession(false);
        if (currentSession != null) {
            jdbc.update("""
                    delete from SPRING_SESSION
                    where PRINCIPAL_NAME = ? and SESSION_ID <> ?
                    """, user.getEmail(), currentSession.getId());
        }
        audit.record("PASSWORD_CHANGED", "app_user", user.getId(), Map.of("email", user.getEmail()));

        /*
         * The session principal was built from the old row and still carries
         * mustChangePassword=true. Replace it in the stored context, otherwise the filter
         * would keep refusing every other call until the user logged in again.
         */
        AppUser refreshed = users.findById(user.getId()).orElseThrow();
        AppUserDetails details = new AppUserDetails(refreshed);
        Authentication updated = UsernamePasswordAuthenticationToken.authenticated(
                details, null, details.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(updated);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }

    private static boolean mustChangePassword() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.getPrincipal() instanceof AppUserDetails details
                && details.isMustChangePassword();
    }

    /**
     * The forwarded header is only trusted when explicitly enabled. Without a trusted
     * proxy in front of the app it is attacker-controlled, and using it for the throttle
     * key would let a client rotate the key on every request.
     */
    private String clientIp(HttpServletRequest request) {
        if (trustForwardedHeaders) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }
}
