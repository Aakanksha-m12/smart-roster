package in.datastraw.roster.security;

/** The authenticated caller, reduced to the facts the API is allowed to use. */
public record CurrentUser(
        Long id,
        String email,
        String displayName,
        String role,
        Long podId,
        Long employeeId) {

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    public boolean isPodLead() {
        return "POD_LEAD".equals(role);
    }

    public boolean isEmployee() {
        return "EMPLOYEE".equals(role);
    }
}
