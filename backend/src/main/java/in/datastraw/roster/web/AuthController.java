package in.datastraw.roster.web;

import in.datastraw.roster.security.AppUser;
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

    public AuthController(AuthenticationManager authenticationManager,
            SecurityContextRepository securityContextRepository,
            LoginAttemptService loginAttempts, AuditService audit,
            CurrentUserService currentUsers, AppUserRepository users,
            PasswordEncoder passwordEncoder, JdbcTemplate jdbc) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.loginAttempts = loginAttempts;
        this.audit = audit;
        this.currentUsers = currentUsers;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jdbc = jdbc;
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
                false,
                csrfToken.getToken(),
                csrfToken.getHeaderName());
    }

    @PostMapping("/login")
    public MeResponse login(@Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest, HttpServletResponse httpResponse,
            CsrfToken csrfToken) {
        String email = request.email().trim();
        String ip = clientIp(httpRequest);
        if (loginAttempts.isBlocked(email, ip)) {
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
                    user.podId(), user.employeeId(), false,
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
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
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
        audit.record("PASSWORD_CHANGED", "app_user", user.getId(), Map.of("email", user.getEmail()));
        return ResponseEntity.noContent().build();
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
