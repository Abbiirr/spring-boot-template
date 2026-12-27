package com.example.starter;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Date;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.auth.enabled=true", "app.auth.issuer=https://issuer.example",
        "app.auth.audience=tasks", "springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityTest {
    private static HttpServer keys;
    private static RSAKey key;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws Exception {
        key = new RSAKeyGenerator(2048).keyID("test").generate();
        keys = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        keys.createContext("/keys", exchange -> {
            var bytes = new JWKSet(key.toPublicJWK()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        keys.start();
        registry.add("app.auth.jwks", () -> "http://127.0.0.1:" + keys.getAddress().getPort() + "/keys");
    }

    @AfterAll
    static void stop() {
        if (keys != null) keys.stop(0);
    }

    private String bearer(String issuer, String audience, long ttl) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject("service").issuer(issuer).audience(audience)
                .expirationTime(Date.from(Instant.now().plusSeconds(ttl))).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
        jwt.sign(new RSASSASigner(key));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void requiresValidToken() throws Exception {
        var path = "/api/v1/tasks/-1";
        mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.status").value(401));
        for (var invalid : new String[]{"Bearer invalid", bearer("https://other.example", "tasks", 300),
                bearer("https://issuer.example", "other", 300), bearer("https://issuer.example", "tasks", -300)}) {
            mvc.perform(get(path).header("Authorization", invalid)).andExpect(status().isUnauthorized());
        }
        mvc.perform(get(path).header("Authorization", bearer("https://issuer.example", "tasks", 300)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Task not found"));
    }

    @Test
    void exposesProbesAndOptInDocumentation() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
    }
}
