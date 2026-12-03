package in.datastraw.roster.web;

import in.datastraw.roster.service.AccountService;
import in.datastraw.roster.web.dto.AccountDtos.AccountRequest;
import in.datastraw.roster.web.dto.AccountDtos.AccountResult;
import in.datastraw.roster.web.dto.AccountDtos.AccountRow;
import in.datastraw.roster.web.dto.AccountDtos.AccountUpdateRequest;
import in.datastraw.roster.web.dto.AccountDtos.ResetPasswordRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Account provisioning is administrator-only. There is no public sign-up: a roster is an
 * internal planning document, so an administrator creates the account and hands over a
 * temporary password that must be replaced on first login.
 */
@RestController
@RequestMapping("/api/accounts")
@PreAuthorize("hasRole('ADMIN')")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public List<AccountRow> list() {
        return accounts.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResult create(@Valid @RequestBody AccountRequest request) {
        return accounts.create(request);
    }

    @PatchMapping("/{id}")
    public AccountRow update(@PathVariable long id,
            @Valid @RequestBody AccountUpdateRequest request) {
        return accounts.update(id, request);
    }

    @PostMapping("/{id}/reset-password")
    public AccountResult resetPassword(@PathVariable long id,
            @Valid @RequestBody ResetPasswordRequest request) {
        return accounts.resetPassword(id, request);
    }
}
