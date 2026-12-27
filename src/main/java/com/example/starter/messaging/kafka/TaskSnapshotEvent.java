package com.example.starter.messaging.kafka;

import java.util.UUID;

record TaskSnapshotEvent(UUID eventId, long taskId, String title) {}
