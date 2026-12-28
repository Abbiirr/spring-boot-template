package com.example.starter.messaging.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true")
class OutboxConfiguration {
    OutboxConfiguration(Environment environment) {
        if (!environment.getProperty("app.kafka.enabled", Boolean.class, false)) {
            throw new IllegalStateException("outbox.enabled requires app.kafka.enabled");
        }
    }
}
