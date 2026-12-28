package com.example.starter.saga;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
@ConditionalOnProperty(name = "app.saga.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SagaController {
    private final SagaService service;

    @PostMapping
    ResponseEntity<OrderView> create(@Valid @RequestBody CreateOrder request) {
        return ResponseEntity.accepted().body(service.create(request));
    }

    @GetMapping("/{id}")
    OrderView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/cancel")
    ResponseEntity<OrderView> cancel(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(service.cancel(id));
    }
}
