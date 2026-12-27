package com.example.starter.integrations.directory;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@ConditionalOnProperty(name = "directory.enabled", havingValue = "true")
public class DirectoryConfiguration {
    @Bean
    DirectoryClient directoryClient(@Value("${directory.base-url}") String base,
                                    @Value("${directory.token}") String token) {
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid directory configuration");
        }
        boolean local = "http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost());
        if ((! "https".equals(uri.getScheme()) && !local) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || (uri.getPath() != null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath()))
                || token.isBlank() || token.contains("\r") || token.contains("\n")) {
            throw new IllegalArgumentException("Invalid directory configuration");
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        RestClient client = RestClient.builder().baseUrl(uri.toString())
                .requestFactory(factory).defaultHeaders(h -> h.setBearerAuth(token)).build();
        return new DirectoryClient(client);
    }
}
