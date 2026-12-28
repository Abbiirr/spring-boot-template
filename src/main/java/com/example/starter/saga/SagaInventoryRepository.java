package com.example.starter.saga;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

interface SagaInventoryRepository extends JpaRepository<SagaInventory, String> {
    /** Use this before every stock change, so that concurrent orders cannot oversell. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SagaInventory> findWithLockBySku(String sku);
}
