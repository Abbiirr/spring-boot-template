package com.example.starter;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.auth.enabled=true", "app.auth.scopes-enabled=true",
        "app.auth.issuer=https://issuer.example", "app.auth.audience=tasks"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScopeAuthorizationTest {
    private static HttpServer keys;
    private static RSAKey key;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws Exception {
        key = new RSAKeyGenerator(2048).keyID("scope-test").generate();
        keys = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        keys.createContext("/keys", exchange -> {
            byte[] bytes = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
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

    private String token(String claim, Object scopes) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().subject("service").issuer("https://issuer.example")
                .audience("tasks").expirationTime(Date.from(Instant.now().plusSeconds(300)));
        if (claim != null) claims.claim(claim, scopes);
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("scope-test").build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void enforcesReadAndWriteScopesIndependently() throws Exception {
        String read = token("scope", "service.read");
        String write = token("scp", List.of("service.write"));
        String neither = token(null, null);
        String body = "{\"title\":\"Scoped task\"}";
        mvc.perform(get("/api/v1/tasks/1").header("Authorization", neither))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mvc.perform(post("/api/v1/tasks").header("Authorization", read).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        MvcResult result = mvc.perform(post("/api/v1/tasks").header("Authorization", write)
                        .contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        String location = result.getResponse().getHeader("Location");
        mvc.perform(get(location).header("Authorization", read)).andExpect(status().isOk());
        mvc.perform(head(location).header("Authorization", read)).andExpect(status().isOk());
        mvc.perform(get(location).header("Authorization", write)).andExpect(status().isForbidden());
        mvc.perform(head(location).header("Authorization", write)).andExpect(status().isForbidden());
    }

    @Test
    void probesRemainPublicAndMissingTokensAreUnauthorized() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/tasks/1")).andExpect(status().isUnauthorized());
    }
}
