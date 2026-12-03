package in.datastraw.roster.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class AccountDtos {

    private AccountDtos() {
    }

    public record AccountRow(
            Long id,
            String email,
            String displayName,
            String role,
            Long podId,
            String podName,
            Long employeeId,
            String employeeName,
            boolean enabled,
            boolean mustChangePassword,
            LocalDateTime lastLoginAt,
            LocalDateTime createdAt) {
    }

    /**
     * Creating an account. A blank password makes the server generate a strong temporary
     * one and return it once; the owner must replace it on first login.
     */
    public record AccountRequest(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank @Size(max = 20) String role,
            Long podId,
            Long employeeId,
            @Size(max = 200) String password) {
    }

    /** Email is immutable: changing it would break the principal stored in live sessions. */
    public record AccountUpdateRequest(
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank @Size(max = 20) String role,
            Long podId,
            Long employeeId,
            @NotNull Boolean enabled) {
    }

    public record ResetPasswordRequest(@Size(max = 200) String password) {
    }

    /**
     * The temporary password is returned exactly once, at creation or reset. It is never
     * stored in clear text and never returned by the list endpoint.
     */
    public record AccountResult(AccountRow account, String temporaryPassword) {
    }
}
