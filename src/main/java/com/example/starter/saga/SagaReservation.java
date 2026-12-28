package com.example.starter.saga;

import com.example.starter.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "saga_reservations")
class SagaReservation extends AssignedIdEntity<UUID> {
    @Id
    private UUID orderId;

    @Column(nullable = false, length = 120)
    private String sku;

    @Column(nullable = false)
    private int quantity;

    protected SagaReservation() {}

    SagaReservation(SagaOrder order) {
        this.orderId = order.id();
        this.sku = order.sku();
        this.quantity = order.quantity();
    }

    @Override
    public UUID getId() { return orderId; }

    String sku() { return sku; }

    int quantity() { return quantity; }
}
