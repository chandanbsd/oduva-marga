package org.oduvamarga.classroom;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class Accounts {
    enum Role { ADMIN, PROFESSOR, STUDENT }

    record Profile(UUID id, String email, String name, Role role, boolean enabled, OffsetDateTime validAfter, OffsetDateTime firstLoginAt) {
        void require(Role expected) {
            if (role != expected) {
                throw ApiErrors.forbidden();
            }
        }
    }

    record NewAccount(@NotBlank @Email @Size(max = 254) String email,
                      @NotBlank @Size(max = 150) String name,
                      @NotNull Role role,
                      @NotBlank @Size(min = 14, max = 128) String temporaryPassword) {
    }

    record EditAccount(@NotBlank @Size(max = 150) String name, boolean enabled) {
    }

    private final JdbcClient db;
    private final KeycloakDirectory directory;

    Accounts(JdbcClient db, KeycloakDirectory directory) {
        this.db = db;
        this.directory = directory;
    }

    Profile signedIn(OidcUser principal) {
        Profile profile = db.sql("select * from profiles where id = :id and enabled")
                .param("id", UUID.fromString(principal.getSubject()))
                .query(Profile.class).optional().orElseThrow(ApiErrors::forbidden);
        if (profile.validAfter() != null && principal.getIssuedAt().isBefore(profile.validAfter().toInstant())) {
            throw ApiErrors.forbidden();
        }
        if (profile.firstLoginAt() == null) {
            db.sql("update profiles set first_login_at = now() where id = :id and first_login_at is null")
                    .param("id", profile.id()).update();
        }
        return profile;
    }

    List<Profile> list(Profile operator) {
        operator.require(Role.ADMIN);
        return db.sql("select * from profiles order by name, id").query(Profile.class).list();
    }

    Profile create(Profile operator, NewAccount input) {
        operator.require(Role.ADMIN);
        String email = input.email().strip().toLowerCase(Locale.ROOT);
        String name = input.name().strip();
        if (db.sql("select exists(select 1 from profiles where email = :email)")
                .param("email", email).query(Boolean.class).single()) {
            throw ApiErrors.conflict("An account already uses this email address.");
        }
        UUID id = directory.create(email, name, input);
        try {
            db.sql("insert into profiles (id, email, name, role, enabled) values (:id, :email, :name, :role, false)")
                    .param("id", id).param("email", email).param("name", name)
                    .param("role", input.role().name()).update();
        } catch (RuntimeException failure) {
            try {
                directory.delete(id);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        // Keep the local profile disabled if the identity server cannot enable the account.
        directory.setEnabled(id, true);
        db.sql("update profiles set enabled = true where id = :id").param("id", id).update();
        return find(id);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    Profile edit(Profile operator, UUID id, EditAccount input) {
        operator.require(Role.ADMIN);
        // Serialize activation changes so two administrators cannot disable each other concurrently.
        db.sql("select id from profiles where role = 'ADMIN' order by id for update").query(UUID.class).list();
        if (!find(operator.id()).enabled()) {
            throw ApiErrors.forbidden();
        }
        if (operator.id().equals(id) && !input.enabled()) {
            throw ApiErrors.invalid("You cannot disable your own account.");
        }
        Profile current = find(id);
        if (input.enabled() && !current.enabled()) {
            directory.setEnabled(id, true);
        }
        Profile updated = db.sql("""
                update profiles set name = :name, enabled = :enabled,
                    valid_after = case when enabled <> :enabled then date_trunc('second', now()) else valid_after end
                where id = :id returning *
                """)
                .param("id", id).param("name", input.name().strip()).param("enabled", input.enabled())
                .query(Profile.class).single();
        if (!input.enabled()) {
            // Persist the LMS access revocation even if the identity server is unavailable.
            directory.setEnabled(id, false);
        }
        return updated;
    }

    private Profile find(UUID id) {
        return db.sql("select * from profiles where id = :id").param("id", id)
                .query(Profile.class).optional().orElseThrow(ApiErrors::notFound);
    }
}
