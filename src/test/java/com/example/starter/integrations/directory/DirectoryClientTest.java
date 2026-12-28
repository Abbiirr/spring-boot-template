package com.example.starter.integrations.directory;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class DirectoryClientTest {
    private HttpServer server;
    private String base;
    private DirectoryClient client;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/entries/", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            path.set(exchange.getRequestURI().getPath());
            boolean failure = exchange.getRequestURI().getPath().endsWith("/fail");
            byte[] body = (failure ? "secret upstream failure" :
                    "{\"id\":\"abc\",\"displayName\":\"Example\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(failure ? 500 : 200, body.length);
            try (OutputStream out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new DirectoryConfiguration().directoryClient(base, "test-token");
    }

    @AfterEach
    void stop() { if (server != null) server.stop(0); }

    @Test
    void readsControlledResponseWithBearerToken() {
        assertThat(client.lookup("abc")).isEqualTo(new DirectoryEntry("abc", "Example"));
        assertThat(path.get()).isEqualTo("/entries/abc");
        assertThat(authorization.get()).isEqualTo("Bearer test-token");
    }

    @Test
    void rejectsInvalidIdsAndSanitizesFailures() {
        assertThatIllegalArgumentException().isThrownBy(() -> client.lookup("../other"));
        assertThatThrownBy(() -> client.lookup("fail"))
                .isInstanceOf(DirectoryUnavailableException.class)
                .hasMessage("Directory service unavailable").hasNoCause();
    }

    @Test
    void rejectsUnsafeConfiguration() {
        DirectoryConfiguration configuration = new DirectoryConfiguration();
        assertThatIllegalArgumentException().isThrownBy(() -> configuration.directoryClient(
                "http://example.com", "token"));
        assertThatIllegalArgumentException().isThrownBy(() -> configuration.directoryClient(
                "https://user@example.com", "token"));
        assertThatIllegalArgumentException().isThrownBy(() -> configuration.directoryClient(
                "https://example.com", ""));
    }
}
