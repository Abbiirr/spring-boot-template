package com.example.starter.saga;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface SagaLedgerRepository extends JpaRepository<SagaLedgerEntry, UUID> {
    Optional<SagaLedgerEntry> findByOrderIdAndEntryType(UUID orderId, SagaLedgerEntry.Type entryType);

    boolean existsByOrderIdAndEntryType(UUID orderId, SagaLedgerEntry.Type entryType);
}
