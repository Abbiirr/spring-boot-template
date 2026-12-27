package com.example.starter.integrations.directory;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public final class DirectoryClient {
    private final RestClient client;

    public DirectoryClient(RestClient client) {
        this.client = client;
    }

    public DirectoryEntry lookup(String id) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid directory identifier");
        }
        try {
            DirectoryEntry entry = client.get().uri("/entries/{id}", id)
                    .retrieve().body(DirectoryEntry.class);
            if (entry == null || !id.equals(entry.id()) || entry.displayName() == null
                    || entry.displayName().length() > 200) {
                throw new DirectoryUnavailableException();
            }
            return entry;
        } catch (RestClientException ex) {
            throw new DirectoryUnavailableException();
        }
    }
}
