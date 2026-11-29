package in.datastraw.roster.security;

import in.datastraw.roster.domain.Employee;
import in.datastraw.roster.web.ApiException;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * The single place that answers "may this caller touch that employee?".
 *
 * Authorisation is enforced here and in the query services, not in the browser. A
 * hidden button is not a permission; every write re-checks the same rule server-side.
 */
@Service
public class ScopeGuard {

    private final CurrentUserService currentUsers;

    public ScopeGuard(CurrentUserService currentUsers) {
        this.currentUsers = currentUsers;
    }

    public boolean isAdmin() {
        return currentUsers.require().isAdmin();
    }

    public boolean canSeeEmployee(Employee employee) {
        CurrentUser user = currentUsers.require();
        if (user.isAdmin()) {
            return true;
        }
        if (user.isPodLead()) {
            return user.podId() != null && Objects.equals(user.podId(), employee.getPodId());
        }
        return user.employeeId() != null && Objects.equals(user.employeeId(), employee.getId());
    }

    public boolean canEditEmployee(Employee employee) {
        CurrentUser user = currentUsers.require();
        if (user.isAdmin()) {
            return true;
        }
        return user.isPodLead()
                && user.podId() != null
                && Objects.equals(user.podId(), employee.getPodId());
    }

    public boolean canApproveLeave(Employee employee) {
        return canEditEmployee(employee);
    }

    public void requireCanEdit(Employee employee) {
        if (!canEditEmployee(employee)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "You do not have permission to change this employee's roster");
        }
    }

    public void requireCanApprove(Employee employee) {
        if (!canApproveLeave(employee)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "You do not have permission to decide leave for this employee");
        }
    }
}
