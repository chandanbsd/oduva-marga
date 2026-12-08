package org.oduvamarga.classroom;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Component
class KeycloakDirectory {
    private record Token(String access_token) {
    }

    private final ClassroomProperties config;
    private final RestClient http;

    KeycloakDirectory(ClassroomProperties config) {
        this.config = config;
        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        http = RestClient.builder().requestFactory(requestFactory).build();
    }

    UUID create(String email, String name, Accounts.NewAccount input) {
        boolean admin = input.role() == Accounts.Role.ADMIN;
        try {
            URI location = http.post().uri(users())
                    .headers(headers -> headers.setBearerAuth(token()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "username", email,
                            "email", email,
                            "firstName", name,
                            "emailVerified", true,
                            "enabled", false,
                            "groups", admin ? List.of("/lms-it-administrators") : List.of(),
                            "requiredActions", admin ? List.of("UPDATE_PASSWORD", "CONFIGURE_TOTP") : List.of("UPDATE_PASSWORD"),
                            "credentials", List.of(Map.of("type", "password", "temporary", true,
                                    "value", input.temporaryPassword()))))
                    .retrieve().toBodilessEntity().getHeaders().getLocation();
            if (location == null || location.getPath() == null) {
                throw unavailable();
            }
            return UUID.fromString(location.getPath().substring(location.getPath().lastIndexOf('/') + 1));
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == 409) {
                throw ApiErrors.conflict("An identity already uses this email address.");
            }
            if (error.getStatusCode().value() == 400) {
                throw ApiErrors.invalid("The identity server rejected the account or password. Check the password policy.");
            }
            throw unavailable();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    void setEnabled(UUID id, boolean enabled) {
        try {
            http.put().uri(users() + "/" + id)
                    .headers(headers -> headers.setBearerAuth(token()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("enabled", enabled))
                    .retrieve().toBodilessEntity();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    void delete(UUID id) {
        try {
            http.delete().uri(users() + "/" + id)
                    .headers(headers -> headers.setBearerAuth(token()))
                    .retrieve().toBodilessEntity();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private String token() {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "client_credentials");
        try {
            Token token = http.post().uri(config.identityRealm() + "/protocol/openid-connect/token")
                    .headers(headers -> headers.setBasicAuth("classroom-provisioning", config.provisioningSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(Token.class);
            if (token == null || token.access_token() == null) {
                throw unavailable();
            }
            return token.access_token();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private String users() {
        return config.identityUrl() + "/admin/realms/oduvamarga/users";
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The identity service did not complete the request.");
    }
}
