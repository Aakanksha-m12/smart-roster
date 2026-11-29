package in.datastraw.roster.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 200) String password) {
    }

    public record ChangePasswordRequest(
            @NotBlank @Size(max = 200) String currentPassword,
            @NotBlank @Size(max = 200) String newPassword) {
    }

    public record MeResponse(
            boolean authenticated,
            Long id,
            String email,
            String displayName,
            String role,
            Long podId,
            Long employeeId,
            boolean mustChangePassword,
            String csrfToken,
            String csrfHeader) {
    }
}
