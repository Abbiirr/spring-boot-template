package com.example.starter.common.config;

import com.example.starter.common.error.ApiErrors;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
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
                            @Value("${app.auth.scopes-enabled:false}") boolean scopesEnabled,
                            @Value("${app.auth.issuer}") String issuer,
                            @Value("${app.auth.jwks}") String jwks,
                            @Value("${app.auth.audience}") String audience) throws Exception {
        Assert.isTrue(enabled || !scopesEnabled, "AUTH_SCOPES_ENABLED requires AUTH_ENABLED");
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
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<java.util.List<String>>("aud",
                        values -> values != null && values.contains(audience)),
                new JwtClaimValidator<java.time.Instant>("exp", java.util.Objects::nonNull)));

        AuthenticationEntryPoint entryPoint = (req, res, ex) -> {
            res.setHeader("WWW-Authenticate", "Bearer");
            ApiErrors.write(mapper, res, 401, "Valid bearer token required");
        };
        return http.authorizeHttpRequests(a -> {
                    a.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                            .requestMatchers("/actuator/health", "/actuator/health/**",
                                    "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs",
                                    "/v3/api-docs/**", "/v3/api-docs.yaml").permitAll();
                    if (scopesEnabled) {
                        a.requestMatchers(HttpMethod.GET, "/**").hasAuthority("SCOPE_service.read")
                                .requestMatchers(HttpMethod.HEAD, "/**").hasAuthority("SCOPE_service.read")
                                .anyRequest().hasAuthority("SCOPE_service.write");
                    } else {
                        a.anyRequest().authenticated();
                    }
                })
                .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.decoder(decoder))
                        .withObjectPostProcessor(new ObjectPostProcessor<BearerTokenAuthenticationFilter>() {
                            @Override
                            public <T extends BearerTokenAuthenticationFilter> T postProcess(T filter) {
                                // By default an unreachable JWKS endpoint surfaces as an unformatted 500.
                                filter.setAuthenticationFailureHandler((req, res, ex) -> {
                                    if (ex instanceof AuthenticationServiceException) {
                                        ApiErrors.write(mapper, res, 503, "Token validation unavailable");
                                    } else {
                                        entryPoint.commence(req, res, ex);
                                    }
                                });
                                return filter;
                            }
                        })
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler((req, res, ex) ->
                                ApiErrors.write(mapper, res, 403, "Access denied")))
                .build();
    }
}
