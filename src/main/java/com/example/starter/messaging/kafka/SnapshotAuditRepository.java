package com.example.starter.messaging.kafka;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SnapshotAuditRepository extends JpaRepository<SnapshotAudit, UUID> {}
