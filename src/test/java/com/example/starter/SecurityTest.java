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
import org.springframework.test.web.servlet.MvcResult;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Date;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.http.MediaType.APPLICATION_JSON;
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
            byte[] bytes = new JWKSet(key.toPublicJWK()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream output = exchange.getResponseBody()) { output.write(bytes); }
        });
        keys.start();
        registry.add("app.auth.jwks", () -> "http://127.0.0.1:" + keys.getAddress().getPort() + "/keys");
    }

    @AfterAll
    static void stop() {
        if (keys != null) keys.stop(0);
    }

    private String bearer(String issuer, String audience, long ttl) throws Exception {
        return bearer(key, issuer, audience, Date.from(Instant.now().plusSeconds(ttl)));
    }

    private String bearer(RSAKey signingKey, String issuer, String audience, Date expiration) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder().subject("service").issuer(issuer);
        if (audience != null) builder.audience(audience);
        if (expiration != null) builder.expirationTime(expiration);
        JWTClaimsSet claims = builder.build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
        jwt.sign(new RSASSASigner(signingKey));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void requiresValidToken() throws Exception {
        String path = "/api/v1/tasks/-1";
        mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.status").value(401));
        for (String invalid : new String[]{"Bearer invalid", bearer("https://other.example", "tasks", 300),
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

    @Test
    void rejectsUntrustedOrIncompleteTokens() throws Exception {
        RSAKey untrusted = new RSAKeyGenerator(2048).keyID("test").generate();
        Date expiration = Date.from(Instant.now().plusSeconds(300));
        for (String token : new String[]{
                bearer(untrusted, "https://issuer.example", "tasks", expiration),
                bearer(key, "https://issuer.example", null, expiration),
                bearer(key, "https://issuer.example", "tasks", null)}) {
            mvc.perform(get("/api/v1/tasks/-1").header("Authorization", token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401));
        }
    }

    @Test
    void protectsMutationsAndAllowsAuthenticatedCreateAndRead() throws Exception {
        String body = "{\"title\":\"Authenticated task\"}";
        mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        String token = bearer("https://issuer.example", "tasks", 300);
        MvcResult result = mvc.perform(post("/api/v1/tasks").header("Authorization", token)
                        .contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.title").value("Authenticated task"))
                .andReturn();
        mvc.perform(get(result.getResponse().getHeader("Location")).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Authenticated task"));
    }
}
