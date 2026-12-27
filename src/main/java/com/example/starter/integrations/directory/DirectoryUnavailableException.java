package com.example.starter.integrations.directory;

public final class DirectoryUnavailableException extends RuntimeException {
    public DirectoryUnavailableException() {
        super("Directory service unavailable");
    }
}
