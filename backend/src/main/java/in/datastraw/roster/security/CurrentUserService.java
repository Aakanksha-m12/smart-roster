package in.datastraw.roster.security;

import in.datastraw.roster.web.ApiException;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class CurrentUserService {

    public Optional<CurrentUser> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        if (authentication.getPrincipal() instanceof AppUserDetails details) {
            return Optional.of(new CurrentUser(
                    details.getId(),
                    details.getEmail(),
                    details.getDisplayName(),
                    details.getRole(),
                    details.getPodId(),
                    details.getEmployeeId()));
        }
        return Optional.empty();
    }

    public CurrentUser require() {
        return current().orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required"));
    }
}
