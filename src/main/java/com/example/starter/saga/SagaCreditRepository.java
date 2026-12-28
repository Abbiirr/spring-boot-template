package com.example.starter.saga;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

interface SagaCreditRepository extends JpaRepository<SagaCredit, Integer> {
    /** Use this before every balance change, so that concurrent orders cannot overdraw the account. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SagaCredit> findWithLockById(Integer id);
}
