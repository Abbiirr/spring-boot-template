package com.example.starter.saga;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateOrder(@NotNull UUID requestId, @NotBlank @Size(max = 120) String sku,
                          @Positive int quantity) {}
