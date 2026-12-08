package org.oduvamarga.classroom;

import java.util.Map;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
class SecurityConfiguration {
    @Bean
    ClientRegistrationRepository clients(ClassroomProperties config) {
        String external = config.issuer() + "/protocol/openid-connect";
        String internal = config.identityRealm() + "/protocol/openid-connect";
        ClientRegistration client = ClientRegistration.withRegistrationId("keycloak")
                .clientName("Oduva Marga")
                .clientId("classroom")
                .clientSecret(config.oidcSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(config.publicUrl() + "/login/oauth2/code/keycloak")
                .scope("openid")
                .authorizationUri(external + "/auth")
                .tokenUri(internal + "/token")
                .jwkSetUri(internal + "/certs")
                .issuerUri(config.issuer())
                .providerConfigurationMetadata(Map.of("end_session_endpoint", external + "/logout"))
                .build();
        return new InMemoryClientRegistrationRepository(client);
    }

    @Bean
    @Order(1)
    SecurityFilterChain health(HttpSecurity http) {
        return http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(requests -> requests.requestMatchers(EndpointRequest.to("health"))
                        .permitAll().anyRequest().denyAll())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain classroom(HttpSecurity http, ClientRegistrationRepository clients,
                                  ClassroomProperties config) {
        var authorization = new DefaultOAuth2AuthorizationRequestResolver(clients, "/oauth2/authorization");
        authorization.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        var logout = new OidcClientInitiatedLogoutSuccessHandler(clients);
        logout.setPostLogoutRedirectUri(config.publicUrl() + "/");
        return http.authorizeHttpRequests(requests -> requests
                        .requestMatchers("/oauth2/authorization/keycloak", "/login/oauth2/code/keycloak",
                                "/login-failed", "/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
                .oauth2Login(login -> login.authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(authorization))
                        .defaultSuccessUrl(config.publicUrl() + "/", true)
                        .failureUrl("/login-failed"))
                .logout(settings -> settings.logoutSuccessHandler(logout))
                .build();
    }
}
