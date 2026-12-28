package com.example.starter.messaging.rabbit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface NotificationReceiptRepository extends JpaRepository<NotificationReceipt, UUID> {}
