package com.example.starter.saga;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = SagaController.class)
@ConditionalOnProperty(name = "app.saga.enabled", havingValue = "true")
class SagaExceptionHandler {
    @ExceptionHandler(SagaException.class)
    ProblemDetail handle(SagaException ex) {
        return ProblemDetail.forStatusAndDetail(ex.status, ex.getMessage());
    }
}

