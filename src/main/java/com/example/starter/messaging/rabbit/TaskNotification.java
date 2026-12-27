package com.example.starter.messaging.rabbit;

import java.util.UUID;

record TaskNotification(UUID eventId, Long taskId) {}
