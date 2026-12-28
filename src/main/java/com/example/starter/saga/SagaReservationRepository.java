package com.example.starter.saga;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SagaReservationRepository extends JpaRepository<SagaReservation, UUID> {}
