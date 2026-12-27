package com.example.starter.common.config;

import com.example.starter.common.error.ApiErrors;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.Assert;

@Configuration
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain api(HttpSecurity http, ObjectMapper mapper,
                            @Value("${app.auth.enabled}") boolean enabled,
                            @Value("${app.auth.issuer}") String issuer,
                            @Value("${app.auth.jwks}") String jwks,
                            @Value("${app.auth.audience}") String audience) throws Exception {
        // This API accepts bearer headers only, never cookie-based credentials.
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable());

        if (!enabled) {
            return http.authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
        }

        Assert.hasText(issuer, "JWT_ISSUER is required");
        Assert.hasText(jwks, "JWT_JWKS_URI is required");
        Assert.hasText(audience, "JWT_AUDIENCE is required");
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<java.util.List<String>>("aud",
                        values -> values != null && values.contains(audience)),
                new JwtClaimValidator<java.time.Instant>("exp", java.util.Objects::nonNull)));

        return http.authorizeHttpRequests(a -> a
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**",
                                "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs",
                                "/v3/api-docs/**", "/v3/api-docs.yaml").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.decoder(decoder))
                        .authenticationEntryPoint((req, res, ex) -> {
                            res.setHeader("WWW-Authenticate", "Bearer");
                            ApiErrors.write(mapper, res, 401, "Valid bearer token required");
                        })
                        .accessDeniedHandler((req, res, ex) ->
                                ApiErrors.write(mapper, res, 403, "Access denied")))
                .build();
    }
}
