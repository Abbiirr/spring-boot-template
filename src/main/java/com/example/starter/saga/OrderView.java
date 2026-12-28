package com.example.starter.saga;

import java.util.UUID;

public record OrderView(UUID id, UUID requestId, String sku, int quantity,
                        String status, String step, int attempts, String lastError) {}
