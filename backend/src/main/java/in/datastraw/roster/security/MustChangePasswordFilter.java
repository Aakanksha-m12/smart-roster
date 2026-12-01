package in.datastraw.roster.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Confines an account flagged {@code must_change_password} to the handful of endpoints it
 * needs to change that password.
 *
 * A provisioned account starts with a temporary credential. Until the owner replaces it,
 * every other API call is refused, so the temporary password cannot be used to read or
 * change roster data. The filter runs inside the security chain, after the security
 * context has been loaded, and only guards {@code /api/**} so the SPA shell still loads.
 */
public final class MustChangePasswordFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (mustChangePassword() && isBlocked(request)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Forbidden\","
                    + "\"status\":403,\"detail\":\"Change your temporary password before using "
                    + "the roster API.\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static boolean mustChangePassword() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.getPrincipal() instanceof AppUserDetails details
                && details.isMustChangePassword();
    }

    private static boolean isBlocked(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/")) {
            return false;
        }
        String method = request.getMethod();
        if ("GET".equals(method) && "/api/auth/me".equals(path)) {
            return false;
        }
        return !"POST".equals(method)
                || (!"/api/auth/logout".equals(path) && !"/api/auth/change-password".equals(path));
    }
}
