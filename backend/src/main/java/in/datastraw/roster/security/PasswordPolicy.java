package in.datastraw.roster.security;

import in.datastraw.roster.web.ApiException;
import org.springframework.http.HttpStatus;

/** A deliberately small, explicit password policy for the change-password endpoint. */
public final class PasswordPolicy {

    private PasswordPolicy() {
    }

    public static void validate(String password) {
        if (password == null || password.length() < 12) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Password must be at least 12 characters long");
        }
        if (!password.chars().anyMatch(Character::isUpperCase)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Password must contain an uppercase letter");
        }
        if (!password.chars().anyMatch(Character::isLowerCase)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Password must contain a lowercase letter");
        }
        if (!password.chars().anyMatch(Character::isDigit)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Password must contain a digit");
        }
        if (password.chars().allMatch(Character::isLetterOrDigit)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Password must contain a symbol");
        }
    }
}
