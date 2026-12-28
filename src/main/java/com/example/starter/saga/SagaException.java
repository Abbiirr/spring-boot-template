package com.example.starter.saga;

import org.springframework.http.HttpStatus;

import java.util.UUID;

class SagaException extends RuntimeException {
    final HttpStatus status;

    SagaException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
}
