package com.example.starter.integrations.directory;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "directory.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DirectoryController {
    private final DirectoryClient client;

    @GetMapping("/api/v1/directory/{id}")
    public DirectoryEntry lookup(@PathVariable("id") String id) {
        return client.lookup(id);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalidIdentifier() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid directory identifier");
    }

    @ExceptionHandler(DirectoryUnavailableException.class)
    ProblemDetail unavailable() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, "Directory service unavailable");
    }
}
