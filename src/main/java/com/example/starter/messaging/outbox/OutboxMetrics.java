package com.example.starter.messaging.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Publishes the backlog and the number of dead events. Each reading counts rows in the database. */
@Component
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true")
@RequiredArgsConstructor
class OutboxMetrics implements MeterBinder {
    private final OutboxRepository events;

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("outbox.events.pending", () -> events.countByStatus(OutboxEvent.Status.PENDING))
                .description("Events that wait for their next attempt").register(registry);
        Gauge.builder("outbox.events.dead", () -> events.countByStatus(OutboxEvent.Status.DEAD))
                .description("Events that need a manual replay").register(registry);
    }
}
