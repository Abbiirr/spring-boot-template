package com.example.starter.saga;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "saga_inventory")
class SagaInventory {
    @Id
    @Column(length = 120)
    private String sku;

    @Column(nullable = false)
    private int available;

    protected SagaInventory() {}

    SagaInventory(String sku, int available) {
        this.sku = sku;
        this.available = available;
    }

    int available() { return available; }

    /** Returns false and changes nothing if there is not enough stock. */
    boolean reserve(int quantity) {
        if (available < quantity) return false;
        available -= quantity;
        return true;
    }

    void release(int quantity) {
        available += quantity;
    }
}
