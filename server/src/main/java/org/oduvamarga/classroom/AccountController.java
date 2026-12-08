package org.oduvamarga.classroom;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AccountController {
    record Session(Accounts.Profile profile, String csrfToken, String csrfHeader) {
    }

    private final Accounts accounts;

    AccountController(Accounts accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/api/session")
    Session session(@AuthenticationPrincipal OidcUser user, CsrfToken csrf) {
        return new Session(accounts.signedIn(user), csrf.getToken(), csrf.getHeaderName());
    }

    @GetMapping("/login-failed")
    ResponseEntity<Void> loginFailed() {
        return ResponseEntity.status(303).location(URI.create("/?login=failed")).build();
    }

    @GetMapping("/api/accounts")
    List<Accounts.Profile> list(@AuthenticationPrincipal OidcUser user) {
        return accounts.list(accounts.signedIn(user));
    }

    @PostMapping("/api/accounts")
    Accounts.Profile create(@AuthenticationPrincipal OidcUser user, @Valid @RequestBody Accounts.NewAccount input) {
        return accounts.create(accounts.signedIn(user), input);
    }

    @PutMapping("/api/accounts/{id}")
    Accounts.Profile edit(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id,
                          @Valid @RequestBody Accounts.EditAccount input) {
        return accounts.edit(accounts.signedIn(user), id, input);
    }
}
